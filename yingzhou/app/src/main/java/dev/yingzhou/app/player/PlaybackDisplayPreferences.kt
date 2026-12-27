package dev.yingzhou.app.player

import android.content.Context
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getFloatSafe
import dev.yingzhou.app.data.getIntSafe

/** Subtitle tracks, timed comments and HUD switches have separate persistent state. */
data class PlaybackDisplayOptions(
    val showTitle: Boolean = true,
    val showTime: Boolean = true,
    val showResolution: Boolean = true,
    val showClock: Boolean = false,
    val showBattery: Boolean = false,
    val showProgress: Boolean = true,
    val showDanmaku: Boolean = true,
    val showSubtitles: Boolean = true,
    val danmakuTextSp: Float = 17f,
    val danmakuArea: Float = .5f,
    val danmakuOpacity: Float = .88f,
    val danmakuSpeed: Float = 1f,
    val danmakuDensity: Int = 24,
    val danmakuColor: Int = -1,
    val useOriginalColors: Boolean = true,
    val showScrolling: Boolean = true,
    val showTop: Boolean = true,
    val showBottom: Boolean = true,
    val filterDuplicates: Boolean = true,
    val danmakuBehindControls: Boolean = false,
    val resizeMode: Int = 0,
    val danmakuGradient: Boolean = false,
    val danmakuGradientStart: Int = DEFAULT_GRADIENT_START,
    val danmakuGradientEnd: Int = DEFAULT_GRADIENT_END,
    /** 描边粗细倍率：0=无描边，1=默认，2=加倍。原地生效不重排弹幕。 */
    val danmakuStroke: Float = 1f,
) {
    // Keep dm-original and dm-color authoritative for v1 users. A gradient is a custom color.
    val danmakuColorMode: DanmakuColorMode get() = when {
        useOriginalColors -> DanmakuColorMode.ORIGINAL
        danmakuGradient -> DanmakuColorMode.GRADIENT
        else -> DanmakuColorMode.SOLID
    }
}

enum class DanmakuColorMode { ORIGINAL, SOLID, GRADIENT }

internal const val DEFAULT_GRADIENT_START = 0xFF65F2D6.toInt()
internal const val DEFAULT_GRADIENT_END = 0xFF91ADFF.toInt()

class PlaybackDisplayPreferences(context: Context, prefsName: String = "playback-display-v1") {
    private val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private fun bool(key: String, fallback: Boolean) = runCatching { prefs.getBooleanSafe(key, fallback) }.getOrDefault(fallback)
    private fun integer(key: String, fallback: Int) = runCatching { prefs.getIntSafe(key, fallback) }.getOrDefault(fallback)
    private fun number(key: String, fallback: Float, min: Float, max: Float): Float {
        val value = runCatching { prefs.getFloatSafe(key, fallback) }.getOrDefault(fallback)
        return if (value.isNaN()) fallback else value.coerceIn(min, max)
    }
    fun read() = PlaybackDisplayOptions(
        bool("title", true), bool("time", true), bool("resolution", true),
        bool("clock", false), bool("battery", false), bool("progress", true),
        bool("danmaku", true), bool("subtitles", true),
        number("dm-font", 17f, 10f, 36f), number("dm-area", .5f, .15f, 1f),
        number("dm-alpha", .88f, .1f, 1f), number("dm-speed", 1f, .5f, 2.5f),
        integer("dm-density", 24).coerceIn(4, 80), integer("dm-color", -1), bool("dm-original", true),
        bool("dm-scroll", true), bool("dm-top", true), bool("dm-bottom", true),
        bool("dm-unique", true), bool("dm-controls", false), integer("resize", 0).coerceIn(0, 2),
        danmakuGradient = bool("dm-gradient", false),
        danmakuGradientStart = integer("dm-gradient-start", DEFAULT_GRADIENT_START),
        danmakuGradientEnd = integer("dm-gradient-end", DEFAULT_GRADIENT_END),
        danmakuStroke = number("dm-stroke", 1f, 0f, 2f))
    fun write(value: PlaybackDisplayOptions) {
        fun Float.safe(fallback: Float, min: Float, max: Float) = if (isNaN()) fallback else coerceIn(min, max)
        val o = value.copy(danmakuTextSp = value.danmakuTextSp.safe(17f, 10f, 36f),
            danmakuArea = value.danmakuArea.safe(.5f, .15f, 1f), danmakuOpacity = value.danmakuOpacity.safe(.88f, .1f, 1f),
            danmakuSpeed = value.danmakuSpeed.safe(1f, .5f, 2.5f), danmakuDensity = value.danmakuDensity.coerceIn(4, 80),
            resizeMode = value.resizeMode.coerceIn(0, 2),
            danmakuStroke = value.danmakuStroke.safe(1f, 0f, 2f))
        prefs.edit().putBoolean("title", o.showTitle).putBoolean("time", o.showTime)
            .putBoolean("resolution", o.showResolution).putBoolean("clock", o.showClock).putBoolean("battery", o.showBattery)
            .putBoolean("progress", o.showProgress).putBoolean("danmaku", o.showDanmaku).putBoolean("subtitles", o.showSubtitles)
            .putFloat("dm-font", o.danmakuTextSp).putFloat("dm-area", o.danmakuArea).putFloat("dm-alpha", o.danmakuOpacity)
            .putFloat("dm-speed", o.danmakuSpeed).putInt("dm-density", o.danmakuDensity).putInt("dm-color", o.danmakuColor)
            .putBoolean("dm-original", o.useOriginalColors).putBoolean("dm-scroll", o.showScrolling).putBoolean("dm-top", o.showTop)
            .putBoolean("dm-bottom", o.showBottom).putBoolean("dm-unique", o.filterDuplicates)
            .putBoolean("dm-controls", o.danmakuBehindControls).putInt("resize", o.resizeMode)
            .putBoolean("dm-gradient", o.danmakuGradient)
            .putInt("dm-gradient-start", o.danmakuGradientStart)
            .putInt("dm-gradient-end", o.danmakuGradientEnd)
            .putFloat("dm-stroke", o.danmakuStroke).apply()
    }
}
