package dev.yingzhou.app.ui.appearance

import androidx.compose.runtime.staticCompositionLocalOf

/** 壁纸是否真生效（启用且有图）：由 YingzhouTheme 根层按
 * AppearanceState.activeWallpaperPath != null 提供，PageAppearanceSurface
 * 以此为门铺图，配色/字影/面板透明度同源切换。预览（HomePresentation
 * previewDark 非空）、短剧等子树可本地 provide false 退出壁纸；
 * 默认 false，无根主题时（如预览工具）不画壁纸。 */
val LocalWallpaperActive = staticCompositionLocalOf { false }
