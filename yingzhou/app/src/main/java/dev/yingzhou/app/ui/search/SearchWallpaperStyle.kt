package dev.yingzhou.app.ui.search

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import dev.yingzhou.app.ui.medialist.MediaQuery
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive
import dev.yingzhou.app.ui.medialist.mediaReadingColor

/**
 * Standalone search destinations should let the navigation-owned wallpaper run
 * continuously through their content. Embedded player search keeps its normal
 * reading surface so controls below video remain visually bounded.
 *
 * With wallpaper disabled this deliberately resolves to the historical surface
 * color instead of changing the non-wallpaper appearance.
 */
internal fun searchUsesWallpaper(wallpaperThrough: Boolean, wallpaperActive: Boolean): Boolean =
    wallpaperThrough && wallpaperActive

@Composable
internal fun searchPageColor(wallpaperThrough: Boolean): Color =
    if (searchUsesWallpaper(wallpaperThrough, LocalWallpaperActive.current)) Color.Transparent else mediaReadingColor()

/** A single local backing for text/controls; never apply this to a whole search page. */
@Composable
internal fun searchPanelColor(wallpaperThrough: Boolean): Color =
    if (searchUsesWallpaper(wallpaperThrough, LocalWallpaperActive.current))
        pageAppearanceColor(dense = true, surface = MaterialTheme.colorScheme.surface)
    else mediaReadingColor()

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
