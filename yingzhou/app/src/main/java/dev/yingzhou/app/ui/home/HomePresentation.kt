package dev.yingzhou.app.ui.home

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.ui.appearance.*
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.LocalThemeNavigation
import dev.yingzhou.app.ui.applyAccentColorScheme
import dev.yingzhou.app.ui.yingzhouThemeColorScheme
import dev.yingzhou.app.ui.yingzhouTypography
import dev.yingzhou.app.themes.ThemeLibrary

/** Same presentation for preview and home. Wallpaper display is disabled
 * app-wide (stored config retained, never rendered): the home theme supplies
 * palette/layout/navigation only, on a solid background like every page. */
@Composable
internal fun HomePresentation(entry: LibraryTheme?, previewDark: Boolean? = null, allowPersonal: Boolean = previewDark == null, content: @Composable () -> Unit) {
    // All non-home routes inherit the root scheme and density.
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
    // 强调色是全局令牌：首页与外观个性化页重算配色时必须同样覆盖，
    // 否则选了紫罗兰设置页变紫、这两页仍是主题蓝（真机反馈）。
    val palette = remember(theme, active, dark, appearance.accent,
        appearance.palette, appearance.customLight, appearance.customDark) {
        applyAccentColorScheme(
            yingzhouThemeColorScheme(theme ?: active, dark, wallpaperRequested = false,
                fallbackPalette = appearance.palette,
                customColors = dev.yingzhou.app.themes.ThemeColors.decode(
                    if (dark) appearance.customDark else appearance.customLight)),
            appearance.accent, dark)
    }
    val type = remember(dark) { yingzhouTypography(wallpaperRequested = false, dark) }
    CompositionLocalProvider(LocalWallpaperActive provides false, LocalPanelAlpha provides 1f,
        LocalContentColor provides palette.onBackground,
        LocalThemeDark provides dark, LocalThemeNavigation provides (theme?.navigation ?: LocalThemeNavigation.current)) {
        MaterialTheme(colorScheme = palette, typography = type, shapes = MaterialTheme.shapes, content = content)
    }
}
