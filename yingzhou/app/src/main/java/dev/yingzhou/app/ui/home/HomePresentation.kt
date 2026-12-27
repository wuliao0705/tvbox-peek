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

/** Same presentation for preview and home. 真身（previewDark == null）继承
 * 根主题的壁纸状态：配色按壁纸档重算，LocalWallpaperActive/LocalPanelAlpha
 * 不覆盖、直接继承根层。预览（previewDark 非空）保真：不带个人壁纸，
 * 本地关 LocalWallpaperActive 并恢复不透明面板，只看被预览主题本身。 */
@Composable
internal fun HomePresentation(entry: LibraryTheme?, previewDark: Boolean? = null, allowPersonal: Boolean = previewDark == null,
    // 主界面/播放界面不受壁纸影响：配色/字影按无壁纸档重算，面板不透明。
    wallpaperExcluded: Boolean = false, content: @Composable () -> Unit) {
    // All non-home routes inherit the root scheme and density.
    if (entry == null && previewDark == null && allowPersonal && !wallpaperExcluded) {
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
    val wallpaper = previewDark == null && !wallpaperExcluded && appearance.activeWallpaperPath != null
    val palette = remember(theme, active, dark, wallpaper, appearance.accent,
        appearance.palette, appearance.customLight, appearance.customDark) {
        applyAccentColorScheme(
            yingzhouThemeColorScheme(theme ?: active, dark, wallpaperRequested = wallpaper,
                fallbackPalette = appearance.palette,
                customColors = dev.yingzhou.app.themes.ThemeColors.decode(
                    if (dark) appearance.customDark else appearance.customLight)),
            appearance.accent, dark)
    }
    val type = remember(dark, wallpaper) { yingzhouTypography(wallpaperRequested = wallpaper, dark) }
    // 预览保真：圆角与字号跟随被预览主题，不借当前主题的形状/密度冒充。
    // 首页真身 entry=活动主题时半径与根主题一致；字号因子只在预览
    // （previewDark 非空）时按 被预览/当前 比例修正，根密度已含当前主题字号。
    // 性能审计 P1-1：shapes 按半径缓存，旧写法每次重组新建整套
    // Shapes，首页路径绕过了根主题的 remember。
    val fallbackShapes = MaterialTheme.shapes
    val shapes = remember(theme?.home?.radiusDp, fallbackShapes) {
        if (theme != null) dev.yingzhou.app.ui.yzShapes(theme.home.radiusDp.coerceIn(8, 20))
        else fallbackShapes
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val previewDensity = if (previewDark != null && theme != null) {
        val factor = (theme.fontScale / (active?.fontScale ?: 0.95f)).coerceIn(.8f, 1.25f)
        androidx.compose.ui.unit.Density(density.density, density.fontScale * factor)
    } else density
    CompositionLocalProvider(LocalContentColor provides palette.onBackground,
        androidx.compose.ui.platform.LocalDensity provides previewDensity,
        LocalThemeDark provides dark, LocalThemeNavigation provides (theme?.navigation ?: LocalThemeNavigation.current)) {
        if (previewDark != null || wallpaperExcluded) {
            // 预览保真/壁纸禁区：根表面不铺个人壁纸（PageAppearanceSurface
            // 以 LocalWallpaperActive 为门），面板恢复不透明。
            SyncBlockAlpha(1f)
            CompositionLocalProvider(LocalWallpaperActive provides false, LocalPanelAlpha provides 1f) {
                MaterialTheme(colorScheme = palette, typography = type, shapes = shapes, content = content)
            }
        } else {
            // 真身不覆盖 LocalWallpaperActive/LocalPanelAlpha，继承根主题。
            MaterialTheme(colorScheme = palette, typography = type, shapes = shapes, content = content)
        }
    }
}
