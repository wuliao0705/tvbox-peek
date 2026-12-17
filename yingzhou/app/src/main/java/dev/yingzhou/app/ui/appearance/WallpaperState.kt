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
    /** 强调色：空表示跟随主题；rose/violet/amber/emerald/ocean/teal/slate。 */
    val accent: String = "",
    /** 液态玻璃：关时底栏与面板退回实色极简样式。 */
    val glassEnabled: Boolean = true,
    /** 底部导航隐藏项（recommend/drama/reading）；首页与设置永远保留。 */
    val hiddenNav: Set<String> = emptySet(),
) {
    /** The compositor must always use this path instead of the retained source path. */
    val activeWallpaperPath: String? get() = wallpaperEffectivePath(wallpaperPath, wallpaperEnabled)

    fun normalized() = copy(
        themeMode = themeMode.takeIf { it in setOf("system", "dark", "light", "schedule") } ?: "system",
        palette = palette.takeIf { it in setOf("teal", "ocean", "slate") } ?: "ocean",
        bottomBarStyle = bottomBarStyle.takeIf { it in setOf("liquid", "frosted", "minimal") } ?: "liquid",
        fontScale = fontScale.finiteRange(.85f, 1.30f, .95f),
        wallpaperEnabled = wallpaperEnabled && wallpaperPath != null,
        wallpaperOpacity = wallpaperOpacity.finiteRange(0f, 1f, DEFAULT_WALLPAPER_OPACITY),
        wallpaperBlur = wallpaperBlur.finiteRange(0f, 32f, DEFAULT_WALLPAPER_BLUR),
        wallpaperScrim = wallpaperScrim.finiteRange(0f, .85f, DEFAULT_WALLPAPER_SCRIM),
        accent = accent.takeIf { it in ACCENT_KEYS } ?: "",
        // 自定义配色 JSON 正常只有几百字节；超长视为损坏丢弃，不让它常驻内存/反复解析。
        customLight = customLight.takeIf { it.length <= 8192 } ?: "",
        customDark = customDark.takeIf { it.length <= 8192 } ?: "",
        hiddenNav = dev.yingzhou.app.ui.NavTabs.normalizeHidden(hiddenNav),
    )

    companion object {
        val ACCENT_KEYS = setOf("ocean", "teal", "slate", "rose", "violet", "amber", "emerald")
        /** 强调色选项（key to 中文名），空 key 为跟随主题。 */
        val ACCENT_OPTIONS = listOf(
            "" to "跟随主题", "ocean" to "海蓝", "teal" to "青碧", "rose" to "玫红",
            "violet" to "紫罗兰", "amber" to "琥珀", "emerald" to "翡翠", "slate" to "石板灰")
    }
}

internal fun wallpaperEffectivePath(path: String?, enabled: Boolean): String? = path?.takeIf { enabled }

/** Absent switch key means legacy behavior; a present key always wins. */
internal fun migratedWallpaperEnabled(hasPreference: Boolean, savedValue: Boolean,
    validSavedImage: Boolean): Boolean = if (hasPreference) savedValue && validSavedImage else validSavedImage

private fun Float.finiteRange(low: Float, high: Float, fallback: Float) =
    if (isFinite()) coerceIn(low, high) else fallback
