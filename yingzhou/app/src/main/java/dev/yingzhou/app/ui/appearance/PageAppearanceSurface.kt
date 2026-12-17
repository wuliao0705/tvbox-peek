package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzImmersiveBackdrop

internal val LocalPanelAlpha = compositionLocalOf { pageAppearanceAlpha(true, true) }

@Composable
private fun resolvedAlpha(dense: Boolean): Float = 1f // solid panels: no wallpaper shows through

/** A local panel color, always opaque now that wallpaper display is disabled. */
@Composable
fun pageAppearanceColor(dense: Boolean = false,
    surface: Color = MaterialTheme.colorScheme.background): Color = surface.copy(
    alpha = resolvedAlpha(dense))

/**
 * 全页沉浸根表面：内容与底栏/安全区共用同一层环境氛围背景。
 * 不用壁纸图片——主题色渐变 + 顶部双光晕 + 底部暗角（见 YzImmersiveBackdrop），
 * 日夜、换主题、换强调色都自动跟随；氛围只画在内容之下，不遮挡任何控件，
 * 卡片/面板仍是不透明实色，可读性与旧版一致，只是页面不再是一块死色平面。
 * dense=true 时氛围收敛（预览/密集页），普通页全强度。
 */
@Composable
fun PageAppearanceSurface(modifier: Modifier = Modifier, dense: Boolean = false,
    pageSurface: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    // 日夜按实际底色亮度判定：主题把背景改深时，即使浅色模式也走夜间氛围，
    // 与 Theme.kt 系统栏图标的判定口径一致。
    val dark = pageSurface.luminance() < .5f
    Surface(modifier = modifier, color = pageSurface, contentColor = contentColor,
        tonalElevation = 0.dp) {
        Box(Modifier.fillMaxSize()) {
            YzImmersiveBackdrop(
                base = pageSurface,
                glow = colors.primary,
                secondaryGlow = colors.tertiary,
                dark = dark,
                modifier = Modifier.fillMaxSize(),
                intensity = if (dense) .55f else 1f,
            )
            Box(Modifier.fillMaxSize(), content = content)
        }
    }
}
