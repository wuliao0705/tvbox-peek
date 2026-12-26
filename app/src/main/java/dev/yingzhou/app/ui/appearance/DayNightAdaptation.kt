package dev.yingzhou.app.ui.appearance

// 作者：无聊
// 日夜间一起适配的纯逻辑：主题浅/深配色、强调色、底栏玻璃、系统栏与阅读预设
// 在 Theme.kt / 阅读页同步切换；壁纸显示已按用户要求关闭，这里只处理保留的
// 壁纸参数与预览，夜间压暗加遮罩，避免亮图在夜间刺眼、文字对比不足。

internal data class WallpaperTreatment(
    val opacity: Float,
    val scrim: Float,
    val blur: Float,
    /** 壁纸之上页面面板的不透明度：用户区块清晰度滑杆真值。 */
    val panelAlpha: Float,
)

internal fun wallpaperTreatment(
    dark: Boolean,
    opacity: Float,
    scrim: Float,
    blur: Float,
    // 区块清晰度由用户自由调节（哥哥 2026-12-26），不再日夜写死。
    blockOpacity: Float = DEFAULT_BLOCK_OPACITY,
): WallpaperTreatment {
    val panel = blockOpacity.coerceIn(MIN_BLOCK_OPACITY, 1f)
    val safeOpacity = opacity.coerceIn(0f, 1f)
    val safeScrim = scrim.coerceIn(0f, .85f)
    val safeBlur = blur.coerceIn(0f, 32f)
    return if (dark) WallpaperTreatment(
        opacity = (safeOpacity * .72f).coerceIn(0f, .72f),
        scrim = maxOf(safeScrim, .42f),
        blur = maxOf(safeBlur, 6f),
        panelAlpha = panel,
    ) else WallpaperTreatment(
        opacity = safeOpacity,
        scrim = safeScrim,
        blur = safeBlur,
        panelAlpha = panel,
    )
}

/** 底栏日夜间处理：透明度/描边/高光/未选中字/选中容器按日夜分开，
 *  日间防透出杂色与暗线高光，夜间更实、防亮图干扰与边缘发灰。 */
internal data class BottomBarTreatment(
    val baseAlpha: Float,
    val borderAlpha: Float,
    val highlightAlpha: Float,
    val unselectedAlpha: Float,
    val selectedContainerAlpha: Float,
)

internal fun bottomBarTreatment(dark: Boolean, style: String, wallpaper: Boolean): BottomBarTreatment {
    val base = when {
        wallpaper && dark -> .97f
        wallpaper -> .92f
        dark -> 1f
        else -> .98f
    }
    return BottomBarTreatment(
        baseAlpha = base,
        // 描边色本身已抬到最低可见对比，alpha 再压到 .3 以下等于没描边：
        // dock 浮在内容上，边缘必须一眼可辨（旧 .28/.38 夜间几乎看不见）。
        borderAlpha = if (dark) .62f else .78f,
        // 高光恒为白色：日间强、夜间弱；极简样式不画高光（只留底线指示）。
        highlightAlpha = if (style == "minimal") 0f else if (dark) .16f else .55f,
        unselectedAlpha = if (dark) .90f else .82f,
        selectedContainerAlpha = if (dark) .26f else .16f,
    )
}

/**
 * 五级表面阶梯（M3 surfaceContainer*）：旧实现把五级压成 background/surface/
 * surfaceVariant 三档，卡片、弹窗、菜单、底栏同色，夜间只剩一团死灰。
 * 这里由主题三色派生五级：夜间逐级变亮并带一点主色/文字色相（不是纯灰抬升），
 * 日间逐级变深；描边保留主题色相，只抬到最低可见对比，不再被中性灰覆盖。
 */
internal data class SurfaceLadder(
    val lowest: Long, val low: Long, val container: Long,
    val high: Long, val highest: Long, val bright: Long, val dim: Long,
    val outline: Long, val outlineVariant: Long,
)

internal fun surfaceLadder(
    dark: Boolean, background: Long, surface: Long, variant: Long,
    primary: Long, onSurface: Long, outline: Long, outlineVariant: Long,
): SurfaceLadder {
    val line = legibleInk(outline, surface, if (dark) 2.6 else 2.4)
    val faint = legibleInk(outlineVariant, surface, if (dark) 1.7 else 1.8)
    return if (dark) {
        val highest = blendInk(blendInk(variant, primary, .10f), onSurface, .10f)
        SurfaceLadder(
            lowest = blendInk(background, surface, .45f), low = surface,
            container = blendInk(surface, variant, .48f), high = variant,
            highest = highest, bright = highest, dim = background,
            outline = line, outlineVariant = faint)
    } else SurfaceLadder(
        lowest = surface, low = blendInk(surface, background, .5f),
        container = background, high = blendInk(background, variant, .55f),
        highest = variant, bright = surface, dim = variant,
        outline = line, outlineVariant = faint)
}
