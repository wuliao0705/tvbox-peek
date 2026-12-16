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
    else -> systemDark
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
        else -> if (dark) listOf(0xFFA9C7FF, 0xFF0B2F6C, 0xFF183F80, 0xFFDDE9FF)
            else listOf(0xFF2563EB, 0xFFFFFFFF, 0xFFE1EBFF, 0xFF12377F)
    }
    val neutrals = when (palette) {
        "teal" -> if (dark) listOf(0xFF101C1B, 0xFFF1F7F5, 0xFF182725, 0xFFF1F7F5,
            0xFF273B37, 0xFFC0D1CC, 0xFF829B94, 0xFF405952)
            else listOf(0xFFF5FAF8, 0xFF172A26, 0xFFFFFFFF, 0xFF172A26,
                0xFFE4F0EB, 0xFF435F56, 0xFF6D8A7F, 0xFFCCDCD5)
        "slate" -> if (dark) listOf(0xFF151C25, 0xFFF0F4FA, 0xFF1D2733, 0xFFF0F4FA,
            0xFF2E3B4B, 0xFFC5CFDC, 0xFF8999AD, 0xFF42556A)
            else listOf(0xFFF5F7FA, 0xFF202B3A, 0xFFFFFFFF, 0xFF202B3A,
                0xFFE7ECF2, 0xFF4D5D70, 0xFF7D8B9E, 0xFFD0D9E5)
        else -> if (dark) listOf(0xFF0E1116, 0xFFF2F3F5, 0xFF171C24, 0xFFF2F3F5,
            0xFF222A36, 0xFFB8C0CC, 0xFF7C8798, 0xFF333E4E)
            else listOf(0xFFF7F7F8, 0xFF1A1D21, 0xFFFFFFFF, 0xFF1A1D21,
                0xFFEEF0F3, 0xFF5A636E, 0xFF8A939E, 0xFFDEE2E8)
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

/** Missing preference keys only. Existing user-selected values must never be migrated. */
internal const val DEFAULT_WALLPAPER_OPACITY = .78f
internal const val DEFAULT_WALLPAPER_BLUR = 4f
internal const val DEFAULT_WALLPAPER_SCRIM = .12f

/** Compact geometry; each full-height selectable cell still exceeds 48dp. */
internal data class BottomBarSpec(val style: String, val heightDp: Int, val radiusDp: Int,
    val insetDp: Int, val elevationDp: Int, val borderDp: Float)
internal fun bottomBarSpec(style: String): BottomBarSpec = when (style) {
    "frosted" -> BottomBarSpec("frosted", 62, 18, 5, 1, .5f)
    "minimal" -> BottomBarSpec("minimal", 62, 14, 5, 0, .5f)
    else -> BottomBarSpec("liquid", 62, 24, 5, 2, .5f)
}
