package dev.yingzhou.app.ui.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import java.io.File

val LocalWallpaperActive = staticCompositionLocalOf { false }

/** One root background for content, floating bar and safe-area; never crop at a bar slot.
 * pageSurface sets the opaque base; image opacity/blur/scrim stay user-owned.
 * Place one full-screen PageAppearanceSurface above it and keep root destinations transparent.
 * blur affects the wallpaper image itself; this is not a live backdrop blur for controls.
 * The appearance screen may render a separate, bounded preview of this same stack.
 */
@Composable
fun AppWallpaper(modifier: Modifier = Modifier,
    pageSurface: Color = MaterialTheme.colorScheme.background) {
    val context = LocalContext.current
    val store = remember(context) { AppearanceStore.get(context) }
    val state by store.state.collectAsState()
    Box(modifier.fillMaxSize().clipToBounds().background(pageSurface.copy(alpha = 1f))) {
        state.activeWallpaperPath?.let { path ->
            AsyncImage(model = File(path), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(state.wallpaperBlur.dp)
                    .graphicsLayer { alpha = state.wallpaperOpacity })
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = state.wallpaperScrim)))
        }
    }
}
