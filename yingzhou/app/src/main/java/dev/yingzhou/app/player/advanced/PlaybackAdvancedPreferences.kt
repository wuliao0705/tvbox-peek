package dev.yingzhou.app.player.advanced

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getIntSafe
import dev.yingzhou.app.data.getStringSafe

class PlaybackAdvancedPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("playback-advanced-v1", Context.MODE_PRIVATE)
    private fun bool(key: String, default: Boolean) = runCatching { prefs.getBooleanSafe(key, default) }.getOrDefault(default)
    private fun number(key: String, default: Float) = runCatching { prefs.getFloatSafe(key, default) }.getOrDefault(default)
    private fun integer(key: String, default: Int) = runCatching { prefs.getIntSafe(key, default) }.getOrDefault(default)

    fun read(): PlaybackAdvancedOptions = PlaybackAdvancedOptions(
        mirrorX = bool("mirror-x", false), mirrorY = bool("mirror-y", false),
        audioMode = bool("audio-mode", false), subtitleSizeSp = number("subtitle-size", 18f),
        subtitleBottomPadding = number("subtitle-padding", .08f),
        subtitleColor = integer("subtitle-color", -1), subtitleBackground = integer("subtitle-background", 0),
        progressAlwaysVisible = bool("progress-always", false),
        autoSwitchSource = bool("auto-switch-source", true),
        adFilter = bool("ad-filter", true),
        backgroundPlay = bool("background-play", false),
    ).normalized()

    fun write(value: PlaybackAdvancedOptions) {
        val safe = value.normalized()
        prefs.edit().putBoolean("mirror-x", safe.mirrorX).putBoolean("mirror-y", safe.mirrorY)
            .putBoolean("audio-mode", safe.audioMode).putFloat("subtitle-size", safe.subtitleSizeSp)
            .putFloat("subtitle-padding", safe.subtitleBottomPadding).putInt("subtitle-color", safe.subtitleColor)
            .putInt("subtitle-background", safe.subtitleBackground)
            .putBoolean("progress-always", safe.progressAlwaysVisible)
            .putBoolean("auto-switch-source", safe.autoSwitchSource)
            .putBoolean("ad-filter", safe.adFilter)
            .putBoolean("background-play", safe.backgroundPlay).apply()
        PlaybackUpgradeFlags.sync(safe)
    }
}

class PlaybackBehaviorPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("playback-behavior-v1", Context.MODE_PRIVATE)

    var order: PlaybackOrder
        get() = runCatching {
            PlaybackOrder.valueOf(prefs.getStringSafe("order", null).orEmpty())
        }.getOrDefault(PlaybackOrder.SEQUENTIAL)
        set(value) { prefs.edit().putString("order", value.name).apply() }

    fun skip(sourceId: String, vodId: String): SkipSegments {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId)
        val intro = runCatching { prefs.getIntSafe("$key.intro", 0) }.getOrDefault(0)
        val outro = runCatching { prefs.getIntSafe("$key.outro", 0) }.getOrDefault(0)
        return SkipSegments(intro, outro).normalized()
    }

    /** per-show 音轨/字幕记忆：与跳过设置同键（源+剧 SHA-256），只存描述符不存轨道下标。 */
    fun trackChoice(sourceId: String, vodId: String, subtitle: Boolean): SavedTrackChoice? {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId) +
            if (subtitle) ".track.text" else ".track.audio"
        return PerShowTrackMemory.decode(
            runCatching { prefs.getStringSafe(key, null) }.getOrNull())
    }

    fun saveTrackChoice(sourceId: String, vodId: String, subtitle: Boolean, value: SavedTrackChoice) {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId) +
            if (subtitle) ".track.text" else ".track.audio"
        prefs.edit().putString(key, PerShowTrackMemory.encode(value)).apply()
    }

    /** 按剧倍速（MisaTV 思路）：同剧记住上次倍速，无记忆返回 null 用全局默认。 */
    fun showSpeed(sourceId: String, vodId: String): Float? {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId) + ".speed"
        val value = runCatching { prefs.getFloatSafe(key, -1f) }.getOrDefault(-1f)
        return value.takeIf { it.isFinite() && it in .25f..8f }
    }

    fun saveShowSpeed(sourceId: String, vodId: String, value: Float) {
        if (!value.isFinite() || value !in .25f..8f) return
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId) + ".speed"
        prefs.edit().putFloat(key, value).apply()
    }

    /** 视频书签（MisaTV「找回一个镜头」）：按剧存集号+时间点。 */
    fun bookmarks(sourceId: String, vodId: String): List<VideoBookmark> {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId) + ".bookmarks"
        return VideoBookmarks.decode(runCatching { prefs.getStringSafe(key, null) }.getOrNull())
    }

    fun saveBookmarks(sourceId: String, vodId: String, value: List<VideoBookmark>) {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId) + ".bookmarks"
        val editor = prefs.edit()
        if (value.isEmpty()) editor.remove(key)
        else editor.putString(key, VideoBookmarks.encode(value))
        editor.apply()
    }

    fun saveSkip(sourceId: String, vodId: String, value: SkipSegments) {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId)
        val safe = value.normalized()
        val editor = prefs.edit()
        if (safe == SkipSegments()) editor.remove("$key.intro").remove("$key.outro")
        else editor.putInt("$key.intro", safe.introSeconds).putInt("$key.outro", safe.outroSeconds)
        editor.apply()
    }
}
