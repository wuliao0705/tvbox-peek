package dev.yingzhou.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.ui.appearance.*
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.LocalThemeNavigation
import dev.yingzhou.app.ui.yingzhouThemeColorScheme
import dev.yingzhou.app.ui.yingzhouTypography
import dev.yingzhou.app.themes.ThemeLibrary
import java.io.File

/** Same presentation for preview and home. Destinations receive null; no global writes. */
@Composable
internal fun HomePresentation(entry: LibraryTheme?, previewDark: Boolean? = null, allowPersonal: Boolean = previewDark == null, content: @Composable () -> Unit) {
    // All non-home routes inherit the root scheme, density and personal wallpaper.
    if (entry == null && previewDark == null && allowPersonal) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        return
    }
    val context = LocalContext.current
    val library by remember(context) { ThemeLibrary.get(context) }.state.collectAsState()
    val appearance by remember(context) { AppearanceStore.get(context) }.state.collectAsState()
    val theme = entry?.manifest
    val active = library.themes.firstOrNull { it.key == library.active }?.manifest
    val dark = previewDark ?: if (allowPersonal) LocalThemeDark.current else
        appearanceIsDark(appearance.themeMode, androidx.compose.foundation.isSystemInDarkTheme())
    val personal = allowPersonal && appearance.activeWallpaperPath != null
    val imagePath = theme?.wallpaper?.let { File(entry.folder, it).absolutePath }
    val tone = rememberWallpaperTone(imagePath)
    val backed = theme?.wallpaper != null || personal
    val resolvedDark = if (tone != null) !wallpaperInkIsDark(tone, theme?.wallpaperOpacity ?: 1f,
        theme?.wallpaperScrim ?: 0f, dark) else dark
    val palette = remember(theme, active, resolvedDark, backed) {
        yingzhouThemeColorScheme(theme ?: active, resolvedDark, backed)
    }
    val type = remember(backed, resolvedDark) { yingzhouTypography(backed, resolvedDark) }
    val alpha = if (theme?.wallpaper != null) panelAlpha(resolvedDark, theme.wallpaperOpacity, theme.wallpaperScrim)
        else panelAlpha(resolvedDark, appearance.wallpaperOpacity, appearance.wallpaperScrim)
    CompositionLocalProvider(LocalWallpaperActive provides backed, LocalPanelAlpha provides alpha,
        LocalContentColor provides palette.onBackground,
        LocalThemeDark provides resolvedDark, LocalThemeNavigation provides (theme?.navigation ?: LocalThemeNavigation.current)) {
        MaterialTheme(colorScheme = palette, typography = type, shapes = MaterialTheme.shapes, content = content)
    }
}

@Composable
internal fun HomeBackground(entry: LibraryTheme?) {
    if (entry?.manifest?.wallpaper == null) { AppWallpaper(); return }
    val m = entry.manifest
    Box(Modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background)) {
        m.wallpaper?.let { path ->
            AsyncImage(model = File(entry.folder, path), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(m.wallpaperBlur.dp).graphicsLayer { alpha = m.wallpaperOpacity })
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = m.wallpaperScrim)))
        }
    }
}
