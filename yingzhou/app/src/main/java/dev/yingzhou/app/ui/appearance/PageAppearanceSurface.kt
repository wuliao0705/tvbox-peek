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
private fun resolvedAlpha(dense: Boolean): Float =
    if (dense && LocalWallpaperActive.current) LocalPanelAlpha.current
    else pageAppearanceAlpha(LocalWallpaperActive.current, dense)

/** A local panel color. Use dense for text/control panels, never a second full-page tint.
 * When PageAppearanceSurface owns the root, inner Scaffold/container colors must be transparent.
 */
@Composable
fun pageAppearanceColor(dense: Boolean = false,
    surface: Color = MaterialTheme.colorScheme.background): Color = surface.copy(
    alpha = resolvedAlpha(dense))

/** One root tint above AppWallpaper, covering content AND the bottom bar / safe-area region.
 * Root destinations must not add another PageAppearanceSurface or opaque Scaffold background.
 * Dense is for local panels only. Explicit reader paper surfaces may remain opaque separately.
 * This composable does not draw wallpaper or implement backdrop blur.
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
