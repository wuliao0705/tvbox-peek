package dev.yingzhou.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.ui.appearance.panelLimit
import dev.yingzhou.app.ui.appearance.panelAlpha
import dev.yingzhou.app.ui.appearance.LocalPanelAlpha
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.material3.Typography
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.staticCompositionLocalOf
import dev.yingzhou.app.themes.ThemeColors
import dev.yingzhou.app.themes.ThemeLibrary
import dev.yingzhou.app.themes.ThemeManifest

/** Navigation and day/night mode are shared by every destination, including home previews. */
internal val LocalThemeNavigation = staticCompositionLocalOf { "liquid" }
internal val LocalThemeDark = staticCompositionLocalOf { false }

/** Selected package supplies colors only; personal wallpaper, font and day/night remain user-owned. */
internal fun yingzhouThemeColorScheme(theme: ThemeManifest?, dark: Boolean,
    wallpaper: Boolean = false): androidx.compose.material3.ColorScheme {
    val requested = ThemeColors.apply(yingzhouColorScheme(theme?.palette ?: "ocean", dark),
        (if (dark) theme?.dark else theme?.light).orEmpty())
    fun mix(a: Color, b: Long, amount: Float) = Color(dev.yingzhou.app.ui.appearance.blendInk(
        a.toArgb().toLong(), b, amount).toInt())
    fun ink(a: Color, on: Color, minimum: Double = 7.0) = Color(dev.yingzhou.app.ui.appearance.legibleInk(
        a.toArgb().toLong(), on.toArgb().toLong(), minimum).toInt())
    // A wallpaper supplies the color; translucent controls use quiet neutral glass.
    val neutral = if (dark) 0xff1c2026L else 0xfff7f8faL
    val surface = if (wallpaper) mix(requested.surface, neutral, .90f) else requested.surface
    val background = if (wallpaper) mix(requested.background, neutral, .90f) else requested.background
    val variant = if (wallpaper) mix(requested.surfaceVariant, neutral, .90f) else requested.surfaceVariant
    // Ink must survive translucent panels, including a near-white photo in night mode.
    val limit = if (wallpaper) Color(panelLimit(dark, background.toArgb().toLong(),
        surface.toArgb().toLong(), variant.toArgb().toLong()).toInt()) else surface
    val text = ink(requested.onSurface, limit, if (wallpaper) 6.5 else 7.0)
    val secondaryText = ink(mix(requested.onSurfaceVariant, text.toArgb().toLong(), .22f),
        limit, if (wallpaper) 5.0 else 7.0)
    val primary = ink(requested.primary, limit, if (wallpaper) 4.6 else 5.0)
    val error = ink(requested.error, limit, 4.6)
    val primaryContainer = if (wallpaper) mix(surface, requested.primary.toArgb().toLong(), .14f) else requested.primaryContainer
    return requested.copy(background = background, surface = surface, surfaceVariant = variant,
        onBackground = if (wallpaper) text else ink(requested.onBackground, background), onSurface = text, onSurfaceVariant = secondaryText,
        primary = primary, onPrimary = ink(requested.onPrimary, primary),
        primaryContainer = primaryContainer, onPrimaryContainer = ink(requested.onPrimaryContainer, primaryContainer),
        error = error, onError = ink(requested.onError, error),
        secondary = secondaryText, onSecondary = surface, secondaryContainer = variant, onSecondaryContainer = text,
        outline = mix(surface, text.toArgb().toLong(), if (dark) .31f else .29f),
        outlineVariant = mix(surface, text.toArgb().toLong(), if (dark) .13f else .11f),
        surfaceBright = variant, surfaceDim = background, surfaceTint = Color.Transparent,
        surfaceContainerLowest = background, surfaceContainerLow = surface, surfaceContainer = surface,
        surfaceContainerHigh = variant, surfaceContainerHighest = variant)
}

/** Resolve the entire scheme together; do not retain a teal base under a new primary. */
internal fun yingzhouColorScheme(palette: String, dark: Boolean): androidx.compose.material3.ColorScheme {
    val p = dev.yingzhou.app.ui.appearance.appearancePalette(palette, dark)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = Color(p.primary), onPrimary = Color(p.onPrimary),
        primaryContainer = Color(p.primaryContainer), onPrimaryContainer = Color(p.onPrimaryContainer),
        secondary = Color(p.onSurfaceVariant), onSecondary = Color(p.surface),
        secondaryContainer = Color(p.surfaceVariant), onSecondaryContainer = Color(p.onSurface),
        tertiary = Color(p.primary), onTertiary = Color(p.onPrimary),
        tertiaryContainer = Color(p.primaryContainer), onTertiaryContainer = Color(p.onPrimaryContainer),
        background = Color(p.background), onBackground = Color(p.onBackground),
        surface = Color(p.surface), onSurface = Color(p.onSurface),
        surfaceVariant = Color(p.surfaceVariant), onSurfaceVariant = Color(p.onSurfaceVariant),
        surfaceTint = Color(p.primary), outline = Color(p.outline), outlineVariant = Color(p.outlineVariant),
        inverseSurface = Color(if (dark) 0xFFEAF0FB else 0xFF1C2940),
        inverseOnSurface = Color(if (dark) 0xFF172033 else 0xFFF1F5FF),
        inversePrimary = Color(dev.yingzhou.app.ui.appearance.appearancePalette(palette, !dark).primary),
        surfaceBright = Color(if (dark) p.surfaceVariant else p.surface),
        surfaceDim = Color(if (dark) p.background else p.surfaceVariant),
        surfaceContainerLowest = Color(p.background), surfaceContainerLow = Color(p.surface),
        surfaceContainer = Color(p.surface), surfaceContainerHigh = Color(p.surfaceVariant),
        surfaceContainerHighest = Color(p.surfaceVariant),
    )
}

@Composable
fun YingzhouTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val appearance by remember(context) { AppearanceStore.get(context) }.state.collectAsState()
    val library by remember(context) { ThemeLibrary.get(context) }.state.collectAsState()
    val selected = library.themes.firstOrNull { it.key == library.active }?.manifest
    val dark = dev.yingzhou.app.ui.appearance.appearanceIsDark(appearance.themeMode, darkTheme)
    // Selection is read at the app root, so settings/reading never revert to a separate palette.
    // A package's preferred mode does not override the user's automatic/manual day/night setting.
    val wallpaper = appearance.activeWallpaperPath != null
    val tone = dev.yingzhou.app.ui.appearance.rememberWallpaperTone(appearance.activeWallpaperPath)
    val inkDark = if (wallpaper && tone != null) dev.yingzhou.app.ui.appearance.wallpaperInkIsDark(
        tone, appearance.wallpaperOpacity, appearance.wallpaperScrim, dark) else !dark
    val surfaceDark = if (wallpaper) !inkDark else dark
    val colors = remember(selected, surfaceDark, wallpaper, appearance.accent) {
        val base = yingzhouThemeColorScheme(selected, surfaceDark, wallpaper)
        // 强调色：用户选定后覆盖主色系，主题其余配色保留。
        if (appearance.accent.isBlank()) base else {
            val p = dev.yingzhou.app.ui.appearance.appearancePalette(appearance.accent, surfaceDark)
            base.copy(primary = Color(p.primary), onPrimary = Color(p.onPrimary),
                primaryContainer = Color(p.primaryContainer),
                onPrimaryContainer = Color(p.onPrimaryContainer),
                tertiary = Color(p.primary), onTertiary = Color(p.onPrimary),
                tertiaryContainer = Color(p.primaryContainer),
                onTertiaryContainer = Color(p.onPrimaryContainer))
        }
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            context.activityOrNull()?.window?.let { window ->
                window.statusBarColor = colors.background.toArgb()
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !surfaceDark
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !surfaceDark
            }
        }
    }
    val type = remember(wallpaper, surfaceDark) { yingzhouTypography(wallpaper, surfaceDark) }
    val density = LocalDensity.current
    // 主题制作的字体缩放全 App 生效：以协议默认 0.95 为基准归一，
    // 内置主题（0.95）不改变用户字号，制作页调大调小立刻可见。
    val themeFontScale = ((selected?.fontScale ?: 0.95f) / 0.95f).coerceIn(.85f, 1.2f)
    // Preserve Android accessibility scaling; this is a bounded user multiplier, not a replacement.
    val scaledDensity = remember(density, appearance.fontScale, themeFontScale) {
        Density(density.density, density.fontScale * appearance.fontScale * themeFontScale)
    }
    // 主题圆角全 App 生效（卡片/按钮/弹窗形状跟随），无主题时与旧版接近。
    val radius = (selected?.home?.radiusDp ?: 14).coerceIn(8, 20)
    CompositionLocalProvider(LocalDensity provides scaledDensity,
        LocalThemeDark provides surfaceDark,
        // 液态玻璃关时底栏退回实色极简样式。
        LocalThemeNavigation provides (if (appearance.glassEnabled)
            (selected?.navigation ?: "liquid") else "minimal"),
        LocalPanelAlpha provides panelAlpha(surfaceDark, appearance.wallpaperOpacity, appearance.wallpaperScrim),
        LocalWallpaperActive provides wallpaper) {
        CompositionLocalProvider(LocalTextStyle provides type.bodyMedium) {
        MaterialTheme(colorScheme = colors, typography = type,
            shapes = Shapes(extraSmall = RoundedCornerShape((radius / 2).dp),
                small = RoundedCornerShape((radius / 2).dp),
                medium = RoundedCornerShape((radius * 2 / 3).dp),
                large = RoundedCornerShape((radius * 6 / 7).dp),
                extraLarge = RoundedCornerShape(radius.dp)), content = content)
        }
    }
}

internal fun yingzhouTypography(wallpaper: Boolean, dark: Boolean): Typography {
    val base = Typography()
    // Ask Android for sans explicitly instead of inheriting decorative device fonts.
    val family = FontFamily.SansSerif
    val textShadow = if (wallpaper) androidx.compose.ui.graphics.Shadow(
        color = if (dark) Color.Black.copy(alpha = .52f) else Color.White.copy(alpha = .55f),
        offset = androidx.compose.ui.geometry.Offset(0f, .6f), blurRadius = 2f) else null
    return Typography(
        // 全层级写死字号/行高（display 原为 M3 默认 57/45/36，与其余层级断档）：
        // 32/28/24 -> 标题 19/15.5/14.5 -> 正文 15/13.5/12.5 -> 标签 13/11.5/11。
        displayLarge = base.displayLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 32.sp, lineHeight = 38.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        displayMedium = base.displayMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        displaySmall = base.displaySmall.copy(fontFamily = family, shadow = textShadow, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        headlineLarge = base.headlineLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = family, shadow = textShadow, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 19.sp, lineHeight = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.1).sp),
        titleMedium = base.titleMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 15.5.sp, lineHeight = 21.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        titleSmall = base.titleSmall.copy(fontFamily = family, shadow = textShadow, fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 15.sp, lineHeight = 22.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 13.5.sp, lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(fontFamily = family, shadow = textShadow, fontSize = 12.5.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
        labelSmall = base.labelSmall.copy(fontFamily = family, shadow = textShadow, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
    )
}

private tailrec fun Context.activityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activityOrNull()
    else -> null
}
