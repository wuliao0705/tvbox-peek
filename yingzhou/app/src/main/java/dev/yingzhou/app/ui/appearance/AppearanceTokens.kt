package dev.yingzhou.app.ui.appearance

/** Plain values keep palette resolution testable without Android or Compose caches. */
internal data class AppearancePalette(
    val primary: Long, val onPrimary: Long, val primaryContainer: Long, val onPrimaryContainer: Long,
    val background: Long, val onBackground: Long, val surface: Long, val onSurface: Long,
    val surfaceVariant: Long, val onSurfaceVariant: Long, val outline: Long, val outlineVariant: Long,
)

internal fun appearanceIsDark(mode: String, systemDark: Boolean): Boolean = when (mode) {
    "dark" -> true
    "light" -> false
    // schedule 在无时钟上下文时退回跟随系统，真实判定走 appearanceIsDarkAt。
    else -> systemDark
}

/** 定时日夜：19:00–07:00 深色，其余浅色（本地时间）。 */
internal const val SCHEDULE_DARK_START_HOUR = 19
internal const val SCHEDULE_DARK_END_HOUR = 7

internal fun appearanceIsDarkAt(mode: String, systemDark: Boolean, hourOfDay: Int): Boolean =
    if (mode == "schedule") {
        val hour = ((hourOfDay % 24) + 24) % 24
        hour >= SCHEDULE_DARK_START_HOUR || hour < SCHEDULE_DARK_END_HOUR
    } else appearanceIsDark(mode, systemDark)

/** 距下一次定时切换的毫秒数（供主题层定时重组，跨界自动翻转）。 */
internal fun millisUntilScheduleFlip(nowMs: Long): Long {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
    val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
    val nextHour = when {
        hour < SCHEDULE_DARK_END_HOUR -> SCHEDULE_DARK_END_HOUR
        hour < SCHEDULE_DARK_START_HOUR -> SCHEDULE_DARK_START_HOUR
        else -> SCHEDULE_DARK_END_HOUR + 24
    }
    val target = (cal.clone() as java.util.Calendar).apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        add(java.util.Calendar.HOUR_OF_DAY, nextHour)
    }
    return (target.timeInMillis - nowMs).coerceIn(1_000L, 24 * 60 * 60 * 1000L)
}

internal fun appearancePalette(palette: String, dark: Boolean): AppearancePalette {
    val accent = when (palette) {
        "teal" -> if (dark) listOf(0xFF80D8CF, 0xFF003833, 0xFF14564F, 0xFFB4F3EA)
            else listOf(0xFF087F78, 0xFFFFFFFF, 0xFFD0F1EC, 0xFF073B36)
        "slate" -> if (dark) listOf(0xFFC2D0E4, 0xFF253448, 0xFF3B4C63, 0xFFE0E9F6)
            else listOf(0xFF526579, 0xFFFFFFFF, 0xFFDCE5EF, 0xFF233446)
        "rose" -> if (dark) listOf(0xFFFFB1C8, 0xFF5E1130, 0xFF7A1E42, 0xFFFFD9E4)
            else listOf(0xFFE11D63, 0xFFFFFFFF, 0xFFFFDCE8, 0xFF5E1130)
        "violet" -> if (dark) listOf(0xFFCDB4FF, 0xFF37215E, 0xFF4A2E7D, 0xFFE9DEFF)
            else listOf(0xFF6D3BD1, 0xFFFFFFFF, 0xFFE7DEFF, 0xFF2C1854)
        "amber" -> if (dark) listOf(0xFFFFCC80, 0xFF4A2C00, 0xFF664000, 0xFFFFE3B3)
            else listOf(0xFFB26A00, 0xFFFFFFFF, 0xFFFFE3B3, 0xFF3D2400)
        "emerald" -> if (dark) listOf(0xFF7FE3B1, 0xFF00391F, 0xFF0B5133, 0xFFC8F5DA)
            else listOf(0xFF067647, 0xFFFFFFFF, 0xFFCDF5DE, 0xFF053B23)
        else -> if (dark) listOf(0xFFF2C572, 0xFF2A1C05, 0xFF4A3410, 0xFFFFE3B3)
            else listOf(0xFFB26A00, 0xFFFFFFFF, 0xFFFFE3B3, 0xFF3D2400)
    }
    // 中性色带强调色相（不是死灰）：夜间底色抬离纯黑、surface/variant 拉开
    // 两级台阶，卡片靠表面明度分层而不是靠阴影；日间底色带色、variant 加深，
    // chip/输入框在白卡与页面底上都分得开。顺序：bg/onBg/surface/onSurface/
    // variant/onVariant/outline/outlineVariant。
    val neutrals = when (palette) {
        "teal" -> if (dark) listOf(0xFF101C1A, 0xFFEAF3EF, 0xFF1B2B28, 0xFFEAF3EF,
            0xFF293F3A, 0xFFB2C6BE, 0xFF5C7A70, 0xFF3A5049)
            else listOf(0xFFEEF4F0, 0xFF1D2B26, 0xFFFCFEFC, 0xFF1D2B26,
                0xFFDDEAE1, 0xFF445A4F, 0xFF92AB9B, 0xFFC2D6C8)
        // 石墨档去蓝：中性炭灰，不再整片蓝灰（哥哥 2026-12-26）。
        "slate" -> if (dark) listOf(0xFF141518, 0xFFF2F0EC, 0xFF1F2126, 0xFFF2F0EC,
            0xFF2D3037, 0xFFC4C2BC, 0xFF7D7F85, 0xFF45484F)
            else listOf(0xFFEDF1F5, 0xFF202B3A, 0xFFFCFDFE, 0xFF202B3A,
                0xFFDEE7EF, 0xFF47596B, 0xFF95A9BC, 0xFFC5D2DF)
        "rose" -> if (dark) listOf(0xFF1C1219, 0xFFF7EBF1, 0xFF2A1B26, 0xFFF7EBF1,
            0xFF3C2836, 0xFFD2B4C4, 0xFF856278, 0xFF543C4C)
            else listOf(0xFFFAF0F4, 0xFF2E1622, 0xFFFFFBFC, 0xFF2E1622,
                0xFFF4DEE8, 0xFF6B4358, 0xFFC292AA, 0xFFE4C3D3)
        "violet" -> if (dark) listOf(0xFF17131F, 0xFFF0EAF9, 0xFF241D33, 0xFFF0EAF9,
            0xFF342A4A, 0xFFC2B4DC, 0xFF72628F, 0xFF483C61)
            else listOf(0xFFF2EFF9, 0xFF271C3D, 0xFFFDFCFF, 0xFF271C3D,
                0xFFE4DCF4, 0xFF574A73, 0xFFA794C6, 0xFFCFC2E6)
        "amber" -> if (dark) listOf(0xFF1D1710, 0xFFF6EEDF, 0xFF2B2117, 0xFFF6EEDF,
            0xFF3E3020, 0xFFD4BE9E, 0xFF8A7350, 0xFF574631)
            else listOf(0xFFF8F1E4, 0xFF2E2412, 0xFFFFFCF5, 0xFF2E2412,
                0xFFF0E0C2, 0xFF66522F, 0xFFB99F6E, 0xFFDCC69A)
        "emerald" -> if (dark) listOf(0xFF101D17, 0xFFEAF4EE, 0xFF1B2C23, 0xFFEAF4EE,
            0xFF294035, 0xFFB0C8B8, 0xFF5C7D6A, 0xFF3A5244)
            else listOf(0xFFEDF5EF, 0xFF1C2B22, 0xFFFCFEFB, 0xFF1C2B22,
                0xFFDCEBE0, 0xFF43594C, 0xFF8FAE9B, 0xFFC0D8C7)
        // 默认档夜间去蓝（哥哥 2026-12-26：整个 App 夜间都是蓝色很难看）：
        // 旧海蓝夜底 070B12→0D1526 整片蓝黑，现改暖石墨——底 121110、
        // 面 1D1B18、变体 2B2722，与暖金主色同温，台阶仍逐级分开；
        // 日间同步改奶油纸面，不再蓝白。palette id 仍叫 ocean 只为兼容存量。
        else -> if (dark) listOf(0xFF121110, 0xFFF5EFE6, 0xFF1D1B18, 0xFFF5EFE6,
            0xFF2B2722, 0xFFC9BBA8, 0xFF8A7A66, 0xFF4A4238)
            else listOf(0xFFF6F1E8, 0xFF2A241C, 0xFFFFFCF6, 0xFF2A241C,
                0xFFEADFCB, 0xFF62543F, 0xFFA08A68, 0xFFD8C6A4)
    }
    return AppearancePalette(accent[0], accent[1], accent[2], accent[3],
        neutrals[0], neutrals[1], neutrals[2], neutrals[3],
        neutrals[4], neutrals[5], neutrals[6], neutrals[7])
}

/** A light root wash leaves the photo visible; local text panels supply their own contrast. */
internal fun pageAppearanceAlpha(wallpaperActive: Boolean, dense: Boolean): Float = when {
    !wallpaperActive -> 1f
    dense -> .42f
    else -> .06f
}

/**
 * 区块清晰度滑杆 → 面板不透明度（纯逻辑）：无壁纸恒实色；密集面
 * （弹窗/底表/阅读卡）直接用滑杆值但保底 .35 防文字落在壁纸上
 * 看不见（与底栏同保底）；普通面按比例更透。旧 pageAppearanceColor
 * 写死 .42/.06，滑杆拖到哪这些面板都不动——现统一走此函数。
 */
internal fun blockPanelAlpha(wallpaperActive: Boolean, dense: Boolean,
    blockOpacity: Float): Float {
    if (!wallpaperActive) return 1f
    val block = blockOpacity.coerceIn(MIN_BLOCK_OPACITY, 1f)
    return if (dense) block.coerceAtLeast(.35f) else (block * .2f).coerceIn(.02f, .2f)
}

/** Missing preference keys only. Existing user-selected values must never be migrated. */
internal const val DEFAULT_WALLPAPER_OPACITY = .78f
internal const val DEFAULT_WALLPAPER_BLUR = 4f
internal const val DEFAULT_WALLPAPER_SCRIM = .12f

/** 区块清晰度（不透明度）默认与下限：越低区块越透、壁纸越清楚。 */
internal const val DEFAULT_BLOCK_OPACITY = .85f
internal const val MIN_BLOCK_OPACITY = .05f

/** Compact geometry; each full-height selectable cell still exceeds 48dp. */
internal data class BottomBarSpec(val style: String, val heightDp: Int, val radiusDp: Int,
    val insetDp: Int, val elevationDp: Int, val borderDp: Float)
internal fun bottomBarSpec(style: String): BottomBarSpec = when (style) {
    "frosted" -> BottomBarSpec("frosted", 62, 18, 5, 1, .5f)
    "minimal" -> BottomBarSpec("minimal", 62, 14, 5, 0, .5f)
    else -> BottomBarSpec("liquid", 62, 24, 5, 2, .5f)
}
