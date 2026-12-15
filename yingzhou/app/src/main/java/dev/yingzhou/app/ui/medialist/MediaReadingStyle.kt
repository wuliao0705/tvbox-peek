package dev.yingzhou.app.ui.medialist

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Local reading paper, not a page tint. Long copy and dense directories must not
 * inherit a translucent wallpaper panel: surface/onSurface stay a matched pair.
 * The surrounding page and its top bar remain transparent for the wallpaper.
 */
@Composable
internal fun mediaReadingColor(): Color = MaterialTheme.colorScheme.surface
