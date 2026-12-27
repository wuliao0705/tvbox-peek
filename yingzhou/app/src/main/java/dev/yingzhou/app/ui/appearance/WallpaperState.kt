package dev.yingzhou.app.ui.appearance

/** The wallpaper file remains durable independently of whether it is currently shown. */
data class AppearanceState(
    // 默认跟随系统，不再默认浅色。
    val themeMode: String = "system",
    val palette: String = "ocean",
    val fontScale: Float = .95f,
    val bottomBarStyle: String = "liquid",
    /** 底部导航栏设计（哥哥 2026-12-26）：显示方式/图标大小/选中彩色图标块。 */
    val bottomBarLabelMode: String = "icon-text",
    val bottomBarIconSize: String = "normal",
    val bottomBarSelectedTile: Boolean = true,
    val wallpaperPath: String? = null,
    /** 用过的壁纸记录（新→旧，最多12张，可切换回）。 */
    val wallpaperHistory: List<String> = emptyList(),
    val wallpaperEnabled: Boolean = false,
    /** 主界面背景：carousel=跟随轮播图（默认），wallpaper=用个人壁纸。 */
    val homeBackgroundMode: String = "carousel",
    val wallpaperOpacity: Float = DEFAULT_WALLPAPER_OPACITY,
    val wallpaperBlur: Float = DEFAULT_WALLPAPER_BLUR,
    val wallpaperScrim: Float = DEFAULT_WALLPAPER_SCRIM,
    /** 区块清晰度：全 App 玻璃区块不透明度，自由调节看清壁纸。 */
    val blockOpacity: Float = DEFAULT_BLOCK_OPACITY,
    val customLight: String = "",
    val customDark: String = "",
    /** 强调色：空表示跟随主题；rose/violet/amber/emerald/ocean/teal/slate。 */
    val accent: String = "",
    /** 液态玻璃：关时底栏与面板退回实色极简样式。 */
    val glassEnabled: Boolean = true,
    /** 底部导航隐藏项；发现区块已删除，旧值归一化剔除。 */
    val hiddenNav: Set<String> = emptySet(),
    /** 底栏中间键顺序（主页恒首、设置恒尾，中间自由排序）。 */
    val navOrder: List<String> = dev.yingzhou.app.ui.NavTabs.HIDEABLE,
    /** 评分盲开/防剧透：默认关；开时详情评分与简介蒙雾面遮罩，点按揭示。 */
    val blindRatingEnabled: Boolean = false,
) {
    /** The compositor must always use this path instead of the retained source path. */
    val activeWallpaperPath: String? get() = wallpaperEffectivePath(wallpaperPath, wallpaperEnabled)

    fun normalized() = copy(
        themeMode = themeMode.takeIf { it in setOf("system", "dark", "light", "schedule") } ?: "system",
        palette = palette.takeIf { it in setOf("teal", "ocean", "slate") } ?: "ocean",
        bottomBarStyle = bottomBarStyle.takeIf { it in setOf("liquid", "frosted", "minimal") } ?: "liquid",
        bottomBarLabelMode = bottomBarLabelMode.takeIf { it in setOf("icon-text", "icon", "text") } ?: "icon-text",
        bottomBarIconSize = bottomBarIconSize.takeIf { it in setOf("small", "normal", "large") } ?: "normal",
        fontScale = fontScale.finiteRange(.85f, 1.30f, .95f),
        wallpaperEnabled = wallpaperEnabled && wallpaperPath != null,
        homeBackgroundMode = homeBackgroundMode.takeIf { it in setOf("carousel", "wallpaper") } ?: "carousel",
        wallpaperHistory = (listOfNotNull(wallpaperPath) + wallpaperHistory)
            .distinct().take(WALLPAPER_HISTORY_MAX),
        wallpaperOpacity = wallpaperOpacity.finiteRange(0f, 1f, DEFAULT_WALLPAPER_OPACITY),
        wallpaperBlur = wallpaperBlur.finiteRange(0f, 32f, DEFAULT_WALLPAPER_BLUR),
        wallpaperScrim = wallpaperScrim.finiteRange(0f, .85f, DEFAULT_WALLPAPER_SCRIM),
        blockOpacity = blockOpacity.finiteRange(MIN_BLOCK_OPACITY, 1f, DEFAULT_BLOCK_OPACITY),
        accent = accent.takeIf { it in ACCENT_KEYS } ?: "",
        // 自定义配色 JSON 正常只有几百字节；超长视为损坏丢弃，不让它常驻内存/反复解析。
        customLight = customLight.takeIf { it.length <= 8192 } ?: "",
        customDark = customDark.takeIf { it.length <= 8192 } ?: "",
        hiddenNav = dev.yingzhou.app.ui.NavTabs.normalizeHidden(hiddenNav),
        navOrder = dev.yingzhou.app.ui.NavTabs.normalizeOrder(navOrder),
    )

    companion object {
        val ACCENT_KEYS = setOf("ocean", "teal", "slate", "rose", "violet", "amber", "emerald")
        /** 强调色选项（key to 中文名），空 key 为跟随主题。 */
        val ACCENT_OPTIONS = listOf(
            "" to "跟随主题", "ocean" to "海蓝", "teal" to "青碧", "rose" to "玫红",
            "violet" to "紫罗兰", "amber" to "琥珀", "emerald" to "翡翠", "slate" to "石板灰")
    }
}

internal const val WALLPAPER_HISTORY_MAX = 12
internal fun wallpaperEffectivePath(path: String?, enabled: Boolean): String? = path?.takeIf { enabled }

/**
 * 日夜模式迁移：旧版默认值写死 "light"，且任何外观保存（底栏/玻璃等）
 * 都会把这个隐式 light 一并落盘，用户从未选过也变成"已选浅色"，每次
 * 打开都是浅色。无版本标记时存量 "light" 视为旧隐式默认，一次性转
 * "system"；带标记后（新版保存过）手动选的 light/dark/system/schedule
 * 一律原样保留，不再回浅色。无效/缺失值回跟随系统。
 */
internal fun migratedThemeMode(versioned: Boolean, saved: String?): String = when {
    saved !in setOf("system", "light", "dark", "schedule") -> "system"
    !versioned && saved == "light" -> "system"
    else -> saved!!
}

/** Absent switch key means legacy behavior; a present key always wins. */
internal fun migratedWallpaperEnabled(hasPreference: Boolean, savedValue: Boolean,
    validSavedImage: Boolean): Boolean = if (hasPreference) savedValue && validSavedImage else validSavedImage

private fun Float.finiteRange(low: Float, high: Float, fallback: Float) =
    if (isFinite()) coerceIn(low, high) else fallback
