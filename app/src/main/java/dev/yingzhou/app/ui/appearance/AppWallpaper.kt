package dev.yingzhou.app.ui.appearance

import androidx.compose.runtime.staticCompositionLocalOf

/** 壁纸是否真生效（启用且有图）：由 YingzhouTheme 根层按
 * AppearanceState.activeWallpaperPath != null 提供，PageAppearanceSurface
 * 以此为门铺图，配色/字影/面板透明度同源切换。预览（HomePresentation
 * previewDark 非空）、短剧等子树可本地 provide false 退出壁纸；
 * 默认 false，无根主题时（如预览工具）不画壁纸。
 *
 * 不受壁纸影响的区域：主界面默认跟随轮播图，用户在壁纸页选
 * 「主界面用壁纸」后主界面改铺个人壁纸（轮播大图本身不变）；
 * 播放界面（含选择/详情界面：
 * 视频区、控件、选集与下方分区不透壁纸、面板不透明、配色与字影
 * 回无壁纸档）。阅读正文恒纯色纸面（SourceReaderScreen），同样
 * 不透壁纸。其余页面壁纸只作背景，遮罩+面板对比保文字可读。 */
val LocalWallpaperActive = staticCompositionLocalOf { false }

/** 壁纸是否适用于当前区域：主界面与播放界面恒不适用，其余适用。 */
internal fun wallpaperAppliesToZone(isHome: Boolean, isPlayback: Boolean,
    homeUsesWallpaper: Boolean = false): Boolean =
    !isPlayback && (!isHome || homeUsesWallpaper)
