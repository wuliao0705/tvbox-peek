package dev.yingzhou.app.player

import android.content.Context
import dev.yingzhou.app.data.getFloatSafe

object PlaybackSpeedRules {
    const val MIN = .25f
    const val MAX = 8f
    fun parse(value: String): Float? = value.trim().replace(',', '.').toFloatOrNull()
        ?.takeIf { it.isFinite() && it in MIN..MAX }
    fun normalize(value: Float, fallback: Float = 1f): Float =
        if (value.isFinite() && value in MIN..MAX) value else fallback
    fun label(value: Float): String = "${("%.2f".format(java.util.Locale.ROOT, value)).trimEnd('0').trimEnd('.')}×"
    val choices = listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 3f, 4f, 5f, 6f, 8f)
}

/** UI speed preferences are independent of selected source and renderer. */
class PlaybackUiPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("playback_ui_v1", Context.MODE_PRIVATE)
    var normalSpeed: Float
        get() = PlaybackSpeedRules.normalize(prefs.getFloatSafe("normal_speed", 1f))
        set(value) { require(value.isFinite() && value in .25f..8f); prefs.edit().putFloat("normal_speed", value).apply() }
    var holdSpeed: Float
        get() = PlaybackSpeedRules.normalize(prefs.getFloatSafe("hold_speed", 2f), 2f)
        set(value) { require(value.isFinite() && value in .25f..8f); prefs.edit().putFloat("hold_speed", value).apply() }
}
