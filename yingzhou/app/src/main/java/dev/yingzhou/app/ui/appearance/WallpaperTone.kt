package dev.yingzhou.app.ui.appearance

internal data class WallpaperTone(val mean: Float, val darkPixel: Float, val lightPixel: Float)

internal fun wallpaperInkIsDark(tone: WallpaperTone, opacity: Float, scrim: Float, baseDark: Boolean): Boolean {
    val base = if (baseDark) .08f else .97f
    return ((tone.mean * opacity + base * (1f - opacity)) * (1f - scrim)) >= .46f
}
