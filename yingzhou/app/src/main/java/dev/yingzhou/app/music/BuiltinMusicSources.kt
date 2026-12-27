package dev.yingzhou.app.music

import org.json.JSONObject
import java.net.URLEncoder

// 作者：无聊
// 内置实时音源（2026-12-26 实测）：只接公开免费、免登录的官方接口，
// 曲库由服务端实时更新，不写死旧链接、不拿失效源充数。
// - Audius：api.audius.co 搜索/热门榜，stream 直链（签名链播放前刷新）。
// - Openverse：api.openverse.org 聚合 Jamendo 等 CC 音乐，url 为
//   Jamendo mp32（320k）直链。两家 2026-12-26 均实测搜索返回真曲目。
// 中文主流曲库仍走用户导入的洛雪/MusicFree + 酷我公开搜索，不内置侵权取链。

object BuiltinMusicSources {
    const val AUDIUS_ID = "builtin-audius"
    const val OPENVERSE_ID = "builtin-openverse"

    fun isBuiltin(pluginId: String): Boolean =
        pluginId == AUDIUS_ID || pluginId == OPENVERSE_ID

    // ---- Audius ----
    fun audiusSearchUrl(query: String, page: Int = 1, limit: Int = 20): String {
        val offset = (page - 1).coerceAtLeast(0) * limit
        return "https://api.audius.co/v1/tracks/search?query=" +
            URLEncoder.encode(query.trim(), "UTF-8") +
            "&limit=$limit&offset=$offset&app_name=Yingzhou"
    }

    fun audiusTrendingUrl(limit: Int = 50): String =
        "https://api.audius.co/v1/tracks/trending?limit=$limit&app_name=Yingzhou"

    fun audiusTrackUrl(id: String): String =
        "https://api.audius.co/v1/tracks/" +
            URLEncoder.encode(id.trim(), "UTF-8") + "?app_name=Yingzhou"

    /** Audius data[] -> 歌曲；只收 is_streamable 且有 stream.url 的。 */
    fun parseAudius(json: String): List<MusicSong> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).mapNotNull { i ->
            val o = data.optJSONObject(i) ?: return@mapNotNull null
            audiusSong(o)
        }
    }

    /** 单曲详情 {data:{...}} 刷新签名 stream 链；失败返回空串。 */
    fun parseAudiusStream(json: String): String {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ""
        val o = root.optJSONObject("data") ?: root
        return o.optJSONObject("stream")?.optString("url").orEmpty()
    }

    private fun audiusSong(o: JSONObject): MusicSong? {
        val id = o.optString("id").trim()
        val title = o.optString("title").trim()
        val stream = o.optJSONObject("stream")?.optString("url").orEmpty()
        if (id.isBlank() || title.isBlank() || stream.isBlank()) return null
        if (o.has("is_streamable") && !o.optBoolean("is_streamable", true)) return null
        if (o.optBoolean("is_stream_gated", false)) return null
        val art = o.optJSONObject("artwork")
        val cover = art?.optString("480x480")?.ifBlank { art.optString("150x150") }
            .orEmpty()
        val raw = JSONObject()
            .put("id", id).put("streamUrl", stream)
            .put("permalink", o.optString("permalink"))
            .toString()
        return MusicSong(
            id = id, title = title,
            artist = o.optJSONObject("user")?.optString("name").orEmpty().trim(),
            album = o.optString("genre").trim(),
            cover = cover,
            durationSec = KuwoSearch.saneDuration(o.optInt("duration", 0)),
            source = "Audius · 内置",
            qualities = listOf("320k"),
            pluginId = AUDIUS_ID, raw = raw,
        )
    }

    fun audiusTrendingSheet(): MusicPlaylist = MusicPlaylist(
        id = "trending", title = "Audius 热门榜",
        source = "Audius · 内置实时", pluginId = AUDIUS_ID,
        isTopList = true, description = "官方热门榜实时更新，可直接播放",
    )

    // ---- Openverse（Jamendo CC 音乐，mp32=320k） ----
    fun openverseSearchUrl(query: String, page: Int = 1): String =
        "https://api.openverse.org/v1/audio/?q=" +
            URLEncoder.encode(query.trim(), "UTF-8") +
            "&category=music&page_size=20&page=${page.coerceAtLeast(1)}" +
            "&filter_dead=true"

    /** Openverse results[] -> 歌曲；只收有直链 url 的音乐。 */
    fun parseOpenverse(json: String): List<MusicSong> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val list = root.optJSONArray("results") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").trim()
            val title = o.optString("title").trim()
            var url = o.optString("url").trim()
            if (id.isBlank() || title.isBlank() || !url.startsWith("http")) {
                return@mapNotNull null
            }
            // Jamendo 低码率档升到 mp32（320k），高音质优先。
            if ("jamendo.com" in url) {
                url = url.replace("format=mp31", "format=mp32")
            }
            val raw = JSONObject()
                .put("id", id).put("streamUrl", url)
                .put("license", o.optString("license"))
                .put("landing", o.optString("foreign_landing_url"))
                .toString()
            MusicSong(
                id = id, title = title,
                artist = o.optString("creator").trim(),
                album = o.optJSONObject("audio_set")?.optString("title")
                    .orEmpty().trim(),
                cover = o.optString("thumbnail").trim(),
                durationSec = KuwoSearch.saneDuration(
                    (o.optLong("duration", 0L) / 1000L).toInt()),
                source = "Openverse · 内置",
                qualities = listOf("320k"),
                pluginId = OPENVERSE_ID, raw = raw,
            )
        }
    }

    /** 内置歌 raw 里的直链（Audius 签名链可能过期，仓储层先刷新）。 */
    fun streamUrlOf(song: MusicSong): String =
        runCatching { JSONObject(song.raw).optString("streamUrl") }
            .getOrDefault("").trim()
}
