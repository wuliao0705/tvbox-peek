package dev.yingzhou.app.ui.appearance

// 作者：无聊
// 日夜间一起适配的纯逻辑：主题浅/深配色、强调色、底栏玻璃、系统栏与阅读预设
// 在 Theme.kt / 阅读页同步切换；壁纸显示已按用户要求关闭，这里只处理保留的
// 壁纸参数与预览，夜间压暗加遮罩，避免亮图在夜间刺眼、文字对比不足。

internal data class WallpaperTreatment(
    val opacity: Float,
    val scrim: Float,
    val blur: Float,
    /** 壁纸之上页面面板的不透明度：夜间更实，保证文字可读。 */
    val panelAlpha: Float,
)

internal fun wallpaperTreatment(
    dark: Boolean,
    opacity: Float,
    scrim: Float,
    blur: Float,
): WallpaperTreatment {
    val safeOpacity = opacity.coerceIn(0f, 1f)
    val safeScrim = scrim.coerceIn(0f, .85f)
    val safeBlur = blur.coerceIn(0f, 32f)
    return if (dark) WallpaperTreatment(
        opacity = (safeOpacity * .72f).coerceIn(0f, .72f),
        scrim = maxOf(safeScrim, .42f),
        blur = maxOf(safeBlur, 6f),
        panelAlpha = .92f,
    ) else WallpaperTreatment(
        opacity = safeOpacity,
        scrim = safeScrim,
        blur = safeBlur,
        panelAlpha = .86f,
    )
}
