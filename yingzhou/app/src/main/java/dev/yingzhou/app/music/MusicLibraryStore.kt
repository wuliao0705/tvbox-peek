package dev.yingzhou.app.music

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import dev.yingzhou.app.data.IncognitoMode
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getLongSafe
import dev.yingzhou.app.data.getStringSafe

// 作者：无聊
// 音乐专区本地库：收藏、自建歌单、最近播放、音质偏好、搜索历史、
// 音源 userVariables（如 SESSDATA，KeyStore AES-GCM 加密存、不回显明文到日志）。

data class UserPlaylist(
    val id: String,
    val title: String,
    val songs: List<MusicSong> = emptyList(),
    val createdAt: Long = 0L,
)

object MusicSongJson {
    fun encode(song: MusicSong): JSONObject = JSONObject()
        .put("id", song.id).put("title", song.title).put("artist", song.artist)
        .put("album", song.album).put("cover", song.cover)
        .put("durationSec", song.durationSec).put("source", song.source)
        .put("qualities", JSONArray(song.qualities)).put("pluginId", song.pluginId)
        .put("raw", song.raw)

    fun decode(o: JSONObject): MusicSong? {
        val id = o.optString("id"); val title = o.optString("title")
        if (id.isBlank() || title.isBlank()) return null
        val qualities = ArrayList<String>()
        o.optJSONArray("qualities")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i)
                .takeIf { it.isNotBlank() }?.let { qualities += it }
        }
        return MusicSong(
            id = id, title = title, artist = o.optString("artist"),
            album = o.optString("album"), cover = o.optString("cover"),
            durationSec = o.optInt("durationSec", 0), source = o.optString("source"),
            qualities = qualities, pluginId = o.optString("pluginId"),
            raw = o.optString("raw"),
        )
    }

    fun encodeList(songs: List<MusicSong>): String =
        JSONArray().apply { songs.forEach { put(encode(it)) } }.toString()

    fun decodeList(json: String): List<MusicSong> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::decode) }
    }
}

class MusicLibraryStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("music_library_v1", Context.MODE_PRIVATE)

    /**
     * 本地库变更代次：收藏/歌单/历史/封面回写后 +1。列表行、详情页
     * 等多入口收集它刷新收藏态，旧版各入口 remember(song.key) 各记
     * 各的，在详情取消收藏回列表红心还在（跨入口不一致）。
     */
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes
    private fun bump() { _changes.value += 1 }

    // ---- 收藏 ----
    @Synchronized fun favorites(): List<MusicSong> =
        MusicSongJson.decodeList(prefs.getStringSafe(KEY_FAVORITES, "[]") ?: "[]")

    @Synchronized fun isFavorite(song: MusicSong): Boolean =
        favorites().any { it.key == song.key }

    @Synchronized fun toggleFavorite(song: MusicSong): Boolean {
        val current = favorites()
        val exists = current.any { it.key == song.key }
        val next = if (exists) current.filterNot { it.key == song.key }
        else listOf(song) + current
        prefs.edit().putString(KEY_FAVORITES, MusicSongJson.encodeList(next)).apply()
        bump()
        return !exists
    }

    // ---- 自建歌单 ----
    @Synchronized fun playlists(): List<UserPlaylist> {
        val arr = runCatching { JSONArray(prefs.getStringSafe(KEY_PLAYLISTS, "[]")) }
            .getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); val title = o.optString("title")
            if (id.isBlank() || title.isBlank()) return@mapNotNull null
            UserPlaylist(id, title,
                MusicSongJson.decodeList(o.optJSONArray("songs")?.toString() ?: "[]"),
                o.optLong("createdAt"))
        }
    }

    private fun savePlaylists(items: List<UserPlaylist>) {
        val arr = JSONArray()
        items.forEach { p ->
            arr.put(JSONObject().put("id", p.id).put("title", p.title)
                .put("createdAt", p.createdAt)
                .put("songs", JSONArray(MusicSongJson.encodeList(p.songs))))
        }
        prefs.edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
        bump()
    }

    @Synchronized fun createPlaylist(title: String): UserPlaylist {
        val playlist = UserPlaylist(
            id = "user:${System.currentTimeMillis()}:${(0..999999).random()}",
            title = title.trim(),
            createdAt = System.currentTimeMillis())
        savePlaylists(playlists() + playlist)
        return playlist
    }

    @Synchronized fun deletePlaylist(id: String) =
        savePlaylists(playlists().filterNot { it.id == id })

    @Synchronized fun addToPlaylist(playlistId: String, song: MusicSong): Boolean {
        var added = false
        savePlaylists(playlists().map { p ->
            if (p.id != playlistId || p.songs.any { it.key == song.key }) p
            else { added = true; p.copy(songs = p.songs + song) }
        })
        return added
    }

    @Synchronized fun removeFromPlaylist(playlistId: String, songKey: String) =
        savePlaylists(playlists().map { p ->
            if (p.id == playlistId) p.copy(songs = p.songs.filterNot { it.key == songKey }) else p
        })

    // ---- 最近播放 / 搜索历史 / 音质 ----
    @Synchronized fun history(): List<MusicSong> =
        MusicSongJson.decodeList(prefs.getStringSafe(KEY_HISTORY, "[]") ?: "[]")

    @Synchronized fun recordPlayed(song: MusicSong) {
        // 无痕模式：不记最近播放（收藏/歌单等显式操作不受影响）。
        if (IncognitoMode.isEnabled) return
        // 空封面依次从 raw picUrl、历史/收藏/歌单已有真图补回，
        // 不把空封面写进最近播放（旧版只查历史+收藏，漏 raw 与歌单）。
        val recovered = MusicCover.normalize(song.cover)
            .ifBlank { MusicCover.fromRaw(song.raw) }
            .ifBlank {
                (history() + favorites() + playlists().flatMap { it.songs })
                    .firstOrNull { it.key == song.key && it.cover.isNotBlank() }
                    ?.let { MusicCover.normalize(it.cover) }.orEmpty()
            }
        val kept = if (recovered.isNotBlank()) song.copy(cover = recovered) else song
        val next = (listOf(kept) + history().filterNot { it.key == song.key }).take(100)
        val times = historyTimes().toMutableMap()
        times[song.key] = System.currentTimeMillis()
        val keptKeys = next.map { it.key }.toSet()
        prefs.edit().putString(KEY_HISTORY, MusicSongJson.encodeList(next))
            .putString(KEY_HISTORY_TIMES, JSONObject(
                times.filterKeys { it in keptKeys }
                    .mapValues { it.value as Any }).toString()).apply()
        bump()
    }

    /** 历史收听时间（song.key -> 毫秒）；旧数据无时间记 0。 */
    @Synchronized fun historyTimes(): Map<String, Long> {
        val o = runCatching { JSONObject(prefs.getStringSafe(KEY_HISTORY_TIMES, "{}")) }
            .getOrDefault(JSONObject())
        return o.keys().asSequence().associateWith { o.optLong(it) }
    }

    @Synchronized fun removeHistory(songKey: String) {
        val next = history().filterNot { it.key == songKey }
        val times = historyTimes().filterKeys { it != songKey }
        prefs.edit().putString(KEY_HISTORY, MusicSongJson.encodeList(next))
            .putString(KEY_HISTORY_TIMES, JSONObject(
                times.mapValues { it.value as Any }).toString()).apply()
        bump()
    }

    @Synchronized fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).remove(KEY_HISTORY_TIMES).apply()
        bump()
    }

    // ---- 音源健康（10 条） ----
    @Synchronized fun sourceHealth(pluginId: String): MusicSourceHealth? {
        val o = runCatching { JSONObject(prefs.getStringSafe(KEY_SOURCE_HEALTH, "{}")) }
            .getOrDefault(JSONObject())
        val h = o.optJSONObject(pluginId) ?: return null
        return MusicSourceHealth(
            success = h.optInt("s"), failure = h.optInt("f"),
            consecutiveFailures = h.optInt("c"),
            lastAtMs = h.optLong("at"), lastError = h.optString("err"))
    }

    @Synchronized fun recordSourceResult(pluginId: String, ok: Boolean, error: String = "") {
        if (pluginId.isBlank()) return
        val next = MusicSourceHealthRules.record(
            sourceHealth(pluginId), ok, error, System.currentTimeMillis())
        val o = runCatching { JSONObject(prefs.getStringSafe(KEY_SOURCE_HEALTH, "{}")) }
            .getOrDefault(JSONObject())
        o.put(pluginId, JSONObject()
            .put("s", next.success).put("f", next.failure)
            .put("c", next.consecutiveFailures)
            .put("at", next.lastAtMs).put("err", next.lastError.take(80)))
        prefs.edit().putString(KEY_SOURCE_HEALTH, o.toString()).apply()
        bump()
    }

    @Synchronized fun searchHistory(): List<String> {
        val arr = runCatching { JSONArray(prefs.getStringSafe(KEY_SEARCH, "[]")) }
            .getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull {
            arr.optString(it).takeIf { s -> s.isNotBlank() }
        }
    }

    @Synchronized fun recordSearch(query: String) {
        val q = query.trim(); if (q.isBlank()) return
        val next = (listOf(q) + searchHistory().filterNot { it == q }).take(20)
        prefs.edit().putString(KEY_SEARCH, JSONArray(next).toString()).apply()
    }

    var preferredQuality: String
        get() = prefs.getStringSafe(KEY_QUALITY, "320k") ?: "320k"
        set(value) { prefs.edit().putString(KEY_QUALITY, value).apply() }

    // ---- 均衡器预设 / 倍速（详情与专区共用，持久化） ----
    /** 预设名只认 EqualizerPresetPolicy 目录，脏值回平直。 */
    var equalizerPreset: String
        get() = EqualizerPresetPolicy.byName(
            prefs.getStringSafe(KEY_EQ_PRESET, EqualizerPresetPolicy.DEFAULT_NAME)
        )?.name ?: EqualizerPresetPolicy.DEFAULT_NAME
        set(value) {
            val name = EqualizerPresetPolicy.byName(value)?.name
                ?: EqualizerPresetPolicy.DEFAULT_NAME
            prefs.edit().putString(KEY_EQ_PRESET, name).apply()
        }

    /** 倍速只认五档，读回吸附，脏值回 1.0。 */
    var playbackSpeed: Float
        get() = MusicSpeedRules.normalize(
            prefs.getFloatSafe(KEY_PLAYBACK_SPEED, MusicSpeedRules.DEFAULT))
        set(value) {
            prefs.edit().putFloat(
                KEY_PLAYBACK_SPEED, MusicSpeedRules.normalize(value)).apply()
        }

    // ---- 歌词显示设置（详情页可调，持久化） ----
    var lyricSettings: LyricSettings
        get() = LyricSettings(
            fontSizeSp = prefs.getFloatSafe(
                KEY_LYRIC_FONT, LyricSettings.DEFAULT_FONT_SP),
            lineSpacing = prefs.getFloatSafe(
                KEY_LYRIC_SPACING, LyricSettings.DEFAULT_LINE_SPACING),
            autoScroll = prefs.getBooleanSafe(KEY_LYRIC_AUTO_SCROLL, true),
            showTranslation = prefs.getBooleanSafe(KEY_LYRIC_TRANSLATION, true),
            offsetMs = prefs.getLongSafe(KEY_LYRIC_OFFSET, 0L),
        ).clamped()
        set(value) {
            val s = value.clamped()
            prefs.edit()
                .putFloat(KEY_LYRIC_FONT, s.fontSizeSp)
                .putFloat(KEY_LYRIC_SPACING, s.lineSpacing)
                .putBoolean(KEY_LYRIC_AUTO_SCROLL, s.autoScroll)
                .putBoolean(KEY_LYRIC_TRANSLATION, s.showTranslation)
                .putLong(KEY_LYRIC_OFFSET, s.offsetMs)
                .apply()
        }

    /**
     * 封面兜底链找到真图后回写收藏/最近/歌单：下次打开直接显示，
     * 不再每首歌重新问洛雪/酷我。只改封面字段，其余原样。
     */
    @Synchronized fun updateCover(songKey: String, cover: String) {
        val url = MusicCover.normalize(cover)
        if (songKey.isBlank() || url.isBlank()) return
        fun patch(songs: List<MusicSong>): List<MusicSong> =
            songs.map { if (it.key == songKey && it.cover != url) {
                it.copy(cover = url)
            } else it }
        val fav = favorites()
        if (fav.any { it.key == songKey && it.cover != url }) {
            prefs.edit().putString(
                KEY_FAVORITES, MusicSongJson.encodeList(patch(fav))).apply()
        }
        val hist = history()
        if (hist.any { it.key == songKey && it.cover != url }) {
            prefs.edit().putString(
                KEY_HISTORY, MusicSongJson.encodeList(patch(hist))).apply()
        }
        val lists = playlists()
        if (lists.any { p -> p.songs.any {
                it.key == songKey && it.cover != url } }) {
            savePlaylists(lists.map { it.copy(songs = patch(it.songs)) })
        }
    }

    // ---- 音源 userVariables（加密） ----
    fun userVariables(pluginId: String): Map<String, String> {
        val stored = prefs.getStringSafe(KEY_VARS_PREFIX + pluginId, "") ?: ""
        if (stored.isBlank()) return emptyMap()
        val plain = runCatching { decrypt(stored) }.getOrNull() ?: return emptyMap()
        val o = runCatching { JSONObject(plain) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associateWith { o.optString(it) }
    }

    fun setUserVariables(pluginId: String, values: Map<String, String>) {
        val o = JSONObject()
        values.forEach { (k, v) -> if (v.isNotBlank()) o.put(k, v) }
        // 加密失败（Keystore 异常）不崩 UI：存空并由上层提示重填。
        val stored = if (o.length() == 0) ""
            else runCatching { encrypt(o.toString()) }.getOrDefault("")
        prefs.edit().putString(KEY_VARS_PREFIX + pluginId, stored).apply()
    }

    fun userVariablesJson(pluginId: String): String =
        JSONObject(userVariables(pluginId)).toString()

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
            }.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipherText, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val parts = stored.split(':', limit = 2)
        require(parts.size == 2) { "密文格式错误" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey(),
            GCMParameterSpec(128, Base64.decode(parts[0], Base64.DEFAULT)))
        return String(cipher.doFinal(Base64.decode(parts[1], Base64.DEFAULT)), Charsets.UTF_8)
    }

    private companion object {
        const val KEY_FAVORITES = "favorites"
        const val KEY_PLAYLISTS = "playlists"
        const val KEY_HISTORY = "history"
        const val KEY_HISTORY_TIMES = "history_times"
        const val KEY_SOURCE_HEALTH = "source_health"
        const val KEY_SEARCH = "search_history"
        const val KEY_QUALITY = "preferred_quality"
        const val KEY_EQ_PRESET = "eq_preset"
        const val KEY_PLAYBACK_SPEED = "playback_speed"
        const val KEY_LYRIC_FONT = "lyric_font_sp"
        const val KEY_LYRIC_SPACING = "lyric_line_spacing"
        const val KEY_LYRIC_AUTO_SCROLL = "lyric_auto_scroll"
        const val KEY_LYRIC_TRANSLATION = "lyric_show_translation"
        const val KEY_LYRIC_OFFSET = "lyric_offset_ms"
        const val KEY_VARS_PREFIX = "user_vars:"
        const val KEY_ALIAS = "yingzhou_music_vars"
    }
}
