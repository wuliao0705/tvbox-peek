package dev.yingzhou.app.ui.appearance

import androidx.compose.runtime.staticCompositionLocalOf

/** Wallpaper display is disabled app-wide: every page uses a solid background.
 * Stored wallpaper configuration/files are retained but never rendered, so this
 * is always false and no provider may turn it back on for a destination. */
val LocalWallpaperActive = staticCompositionLocalOf { false }
