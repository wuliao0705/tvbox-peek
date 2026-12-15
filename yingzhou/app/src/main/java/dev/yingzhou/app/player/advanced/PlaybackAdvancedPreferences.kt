package dev.yingzhou.app.player.advanced

import android.content.Context

class PlaybackAdvancedPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("playback-advanced-v1", Context.MODE_PRIVATE)
    private fun bool(key: String, default: Boolean) = runCatching { prefs.getBoolean(key, default) }.getOrDefault(default)
    private fun number(key: String, default: Float) = runCatching { prefs.getFloat(key, default) }.getOrDefault(default)
    private fun integer(key: String, default: Int) = runCatching { prefs.getInt(key, default) }.getOrDefault(default)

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
            PlaybackOrder.valueOf(prefs.getString("order", null).orEmpty())
        }.getOrDefault(PlaybackOrder.SEQUENTIAL)
        set(value) { prefs.edit().putString("order", value.name).apply() }

    fun skip(sourceId: String, vodId: String): SkipSegments {
        val key = PlaybackPreferenceKeys.skipKey(sourceId, vodId)
        val intro = runCatching { prefs.getInt("$key.intro", 0) }.getOrDefault(0)
        val outro = runCatching { prefs.getInt("$key.outro", 0) }.getOrDefault(0)
        return SkipSegments(intro, outro).normalized()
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
