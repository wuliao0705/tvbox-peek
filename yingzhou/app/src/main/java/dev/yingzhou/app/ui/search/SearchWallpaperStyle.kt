package dev.yingzhou.app.ui.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import dev.yingzhou.app.ui.medialist.MediaQuery
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive

/** 壁纸已全 App 关闭，沉浸氛围层（主题渐变+光晕）是页面底：搜索页不再铺实色
 * 阅读面盖住氛围层，面板改半透明玻璃（surface .78），文字仍与 onSurface 成对可读。
 * 参数保留只为旧调用点兼容。 */
internal fun searchUsesWallpaper(wallpaperThrough: Boolean, wallpaperActive: Boolean): Boolean = false

@Composable
internal fun searchPageColor(wallpaperThrough: Boolean): Color = Color.Transparent

/**
 * 玻璃面板色：透出氛围光晕又托得住正文；整页底色一律透明。
 * 透度走设计系统日夜令牌（夜间背景深、面板更实才可读），按当前配色明度判日夜，
 * 跟随 App 内主题而非系统开关。
 */
@Composable
internal fun searchPanelColor(wallpaperThrough: Boolean): Color {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val alpha = if (dark) dev.yingzhou.app.ui.YzAlpha.glassDark
        else dev.yingzhou.app.ui.YzAlpha.glassLight
    return colors.surfaceContainerLow.copy(alpha = alpha)
}

/** Keep the shared input's IME/actions/semantics, replacing only its search-local fill. */
@Composable
internal fun SearchQuery(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    onSubmit: (() -> Unit)? = null,
    submitEnabled: Boolean = true,
    wallpaperThrough: Boolean = false,
    onPanel: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val fill = if (searchUsesWallpaper(wallpaperThrough, LocalWallpaperActive.current)) {
        if (onPanel) Color.Transparent else searchPanelColor(wallpaperThrough)
    } else colors.surfaceContainerLow
    MaterialTheme(colorScheme = colors.copy(surfaceContainerLow = fill)) {
        MediaQuery(value, onChange, hint, modifier, onSubmit, submitEnabled)
    }
}
