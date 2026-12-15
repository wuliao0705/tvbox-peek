package dev.yingzhou.app.ui.appearance

/** The wallpaper file remains durable independently of whether it is currently shown. */
data class AppearanceState(
    val themeMode: String = "light",
    val palette: String = "ocean",
    val fontScale: Float = .95f,
    val bottomBarStyle: String = "liquid",
    val wallpaperPath: String? = null,
    val wallpaperEnabled: Boolean = false,
    val wallpaperOpacity: Float = DEFAULT_WALLPAPER_OPACITY,
    val wallpaperBlur: Float = DEFAULT_WALLPAPER_BLUR,
    val wallpaperScrim: Float = DEFAULT_WALLPAPER_SCRIM,
    val customLight: String = "",
    val customDark: String = "",
) {
    /** The compositor must always use this path instead of the retained source path. */
    val activeWallpaperPath: String? get() = wallpaperEffectivePath(wallpaperPath, wallpaperEnabled)

    fun normalized() = copy(
        themeMode = themeMode.takeIf { it in setOf("system", "dark", "light") } ?: "light",
        palette = palette.takeIf { it in setOf("teal", "ocean", "slate") } ?: "ocean",
        bottomBarStyle = bottomBarStyle.takeIf { it in setOf("liquid", "frosted", "minimal") } ?: "liquid",
        fontScale = fontScale.finiteRange(.85f, 1.15f, .95f),
        wallpaperEnabled = wallpaperEnabled && wallpaperPath != null,
        wallpaperOpacity = wallpaperOpacity.finiteRange(0f, 1f, DEFAULT_WALLPAPER_OPACITY),
        wallpaperBlur = wallpaperBlur.finiteRange(0f, 32f, DEFAULT_WALLPAPER_BLUR),
        wallpaperScrim = wallpaperScrim.finiteRange(0f, .85f, DEFAULT_WALLPAPER_SCRIM),
    )
}

internal fun wallpaperEffectivePath(path: String?, enabled: Boolean): String? = path?.takeIf { enabled }

/** Absent switch key means legacy behavior; a present key always wins. */
internal fun migratedWallpaperEnabled(hasPreference: Boolean, savedValue: Boolean,
    validSavedImage: Boolean): Boolean = if (hasPreference) savedValue && validSavedImage else validSavedImage

private fun Float.finiteRange(low: Float, high: Float, fallback: Float) =
    if (isFinite()) coerceIn(low, high) else fallback
