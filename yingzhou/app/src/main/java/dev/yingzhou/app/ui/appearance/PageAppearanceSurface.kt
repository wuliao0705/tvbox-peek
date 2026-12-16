package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.compositionLocalOf

internal val LocalPanelAlpha = compositionLocalOf { pageAppearanceAlpha(true, true) }

@Composable
private fun resolvedAlpha(dense: Boolean): Float = 1f // solid pages: no wallpaper shows through

/** A local panel color, always opaque now that wallpaper display is disabled. */
@Composable
fun pageAppearanceColor(dense: Boolean = false,
    surface: Color = MaterialTheme.colorScheme.background): Color = surface.copy(
    alpha = resolvedAlpha(dense))

/** One opaque root surface covering content AND the bottom bar / safe-area region.
 * No wallpaper is drawn anywhere; every destination sits on this solid color.
 */
@Composable
fun PageAppearanceSurface(modifier: Modifier = Modifier, dense: Boolean = false,
    pageSurface: Color = MaterialTheme.colorScheme.background,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    content: @Composable BoxScope.() -> Unit) {
    val alpha = resolvedAlpha(dense)
    Surface(modifier = modifier, color = pageSurface.copy(alpha = alpha), contentColor = contentColor,
        tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
        Box(Modifier.fillMaxSize(), content = content)
    }
}
