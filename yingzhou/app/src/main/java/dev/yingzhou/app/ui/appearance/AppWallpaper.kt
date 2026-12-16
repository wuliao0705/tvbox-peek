package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/** Wallpaper display is disabled app-wide: every page uses a solid background.
 * Stored wallpaper configuration/files are retained but never rendered, so this
 * is always false and no provider may turn it back on for a destination. */
val LocalWallpaperActive = staticCompositionLocalOf { false }

/** Solid page background only. Kept as the single former wallpaper entry point
 * (e.g. the reader) so no caller can paint a wallpaper image behind a page. */
@Composable
fun AppWallpaper(modifier: Modifier = Modifier,
    pageSurface: Color = MaterialTheme.colorScheme.background) {
    Box(modifier.fillMaxSize().background(pageSurface.copy(alpha = 1f)))
}
