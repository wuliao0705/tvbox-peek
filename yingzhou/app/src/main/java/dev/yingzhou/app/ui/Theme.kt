package dev.yingzhou.app.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.appearance.AppearanceStore
import dev.yingzhou.app.ui.appearance.panelLimit
import dev.yingzhou.app.ui.appearance.LocalPanelAlpha
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.material3.Typography
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.compositionLocalOf
import dev.yingzhou.app.themes.ThemeColors
import dev.yingzhou.app.themes.ThemeLibrary
import dev.yingzhou.app.themes.ThemeManifest

/** Navigation and day/night mode are shared by every destination, including home previews. */
internal val LocalThemeNavigation = compositionLocalOf { "liquid" }
internal val LocalThemeDark = compositionLocalOf { false }

/** Selected package supplies colors only; personal wallpaper, font and day/night remain user-owned. */
internal fun yingzhouThemeColorScheme(theme: ThemeManifest?, dark: Boolean,
    wallpaperRequested: Boolean = false,
    fallbackPalette: String = "ocean",
    customColors: Map<String, Long> = emptyMap()): androidx.compose.material3.ColorScheme {
    // Wallpaper display is disabled app-wide; ignore any wallpaper request so
    // every page resolves to the solid theme palette.
    val wallpaper = false
    // 无活动主题时用外观里保存的基础配色与自定义配色（原只认 ocean，设置不生效）。
    val requested = ThemeColors.apply(
        yingzhouColorScheme(theme?.palette ?: fallbackPalette, dark),
        (if (dark) theme?.dark else theme?.light) ?: customColors)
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
    // 次级文字只守可读下限（夜间 5.4 / 日间 5.0），不再混向正文色并强拉到 7:1：
    // 旧做法把 onSurfaceVariant 拉得与正文几乎同亮，标题/副题层级一起消失。
    // 同时对 surface/variant/background 三种落点都验，chip 与卡片上不掉对比。
    fun inkAll(a: Color, minimum: Double): Color {
        var result = a
        for (on in listOf(surface, variant, background)) result = ink(result, on, minimum)
        return result
    }
    val secondaryText = inkAll(requested.onSurfaceVariant, if (dark) 5.4 else 5.0)
    val primary = inkAll(requested.primary, 4.6)
    val error = inkAll(requested.error, 4.6)
    val primaryContainer = if (wallpaper) mix(surface, requested.primary.toArgb().toLong(), .14f) else requested.primaryContainer
    val ladder = dev.yingzhou.app.ui.appearance.surfaceLadder(dark,
        background.toArgb().toLong(), surface.toArgb().toLong(), variant.toArgb().toLong(),
        primary.toArgb().toLong(), text.toArgb().toLong(),
        requested.outline.toArgb().toLong(), requested.outlineVariant.toArgb().toLong())
    // secondary 带主色相（旧值等于次级灰字，选中态与普通文字分不开）；
    // secondaryContainer 是 variant 掺主色的浅容器，不再与 chip 底同色。
    val secondary = inkAll(mix(primary, secondaryText.toArgb().toLong(), .38f), 4.6)
    val secondaryContainer = mix(variant, primary.toArgb().toLong(), if (dark) .18f else .14f)
    val inverseSurface = mix(text, primary.toArgb().toLong(), .08f)
    return requested.copy(background = background, surface = surface, surfaceVariant = variant,
        onBackground = if (wallpaper) text else ink(requested.onBackground, background), onSurface = text, onSurfaceVariant = secondaryText,
        primary = primary, onPrimary = ink(requested.onPrimary, primary, 4.6),
        primaryContainer = primaryContainer,
        onPrimaryContainer = ink(requested.onPrimaryContainer, primaryContainer, if (dark) 5.4 else 5.0),
        error = error, onError = ink(requested.onError, error, 4.6),
        onErrorContainer = ink(requested.onErrorContainer, requested.errorContainer, if (dark) 5.4 else 5.0),
        secondary = secondary, onSecondary = ink(surface, secondary, 4.6),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = ink(text, secondaryContainer, if (dark) 5.4 else 5.0),
        tertiary = inkAll(requested.tertiary, 4.6),
        onTertiary = ink(requested.onTertiary, inkAll(requested.tertiary, 4.6), 4.6),
        onTertiaryContainer = ink(requested.onTertiaryContainer, requested.tertiaryContainer,
            if (dark) 5.4 else 5.0),
        outline = Color(ladder.outline.toInt()), outlineVariant = Color(ladder.outlineVariant.toInt()),
        surfaceBright = Color(ladder.bright.toInt()), surfaceDim = Color(ladder.dim.toInt()),
        surfaceTint = Color.Transparent,
        surfaceContainerLowest = Color(ladder.lowest.toInt()),
        surfaceContainerLow = Color(ladder.low.toInt()),
        surfaceContainer = Color(ladder.container.toInt()),
        surfaceContainerHigh = Color(ladder.high.toInt()),
        surfaceContainerHighest = Color(ladder.highest.toInt()),
        inverseSurface = inverseSurface,
        inverseOnSurface = ink(background, inverseSurface, 7.0),
        inversePrimary = ink(primary, inverseSurface, 4.6))
}

/** Resolve the entire scheme together; do not retain a teal base under a new primary. */
internal fun yingzhouColorScheme(palette: String, dark: Boolean): androidx.compose.material3.ColorScheme {
    val p = dev.yingzhou.app.ui.appearance.appearancePalette(palette, dark)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val ladder = dev.yingzhou.app.ui.appearance.surfaceLadder(dark, p.background, p.surface,
        p.surfaceVariant, p.primary, p.onSurface, p.outline, p.outlineVariant)
    fun mix(a: Long, b: Long, amount: Float) =
        Color(dev.yingzhou.app.ui.appearance.blendInk(a, b, amount).toInt())
    return base.copy(
        primary = Color(p.primary), onPrimary = Color(p.onPrimary),
        primaryContainer = Color(p.primaryContainer), onPrimaryContainer = Color(p.onPrimaryContainer),
        secondary = mix(p.primary, p.onSurfaceVariant, .38f), onSecondary = Color(p.surface),
        secondaryContainer = mix(p.surfaceVariant, p.primary, if (dark) .18f else .14f),
        onSecondaryContainer = Color(p.onSurface),
        tertiary = Color(p.primary), onTertiary = Color(p.onPrimary),
        tertiaryContainer = mix(p.primaryContainer, p.surfaceVariant, .3f),
        onTertiaryContainer = Color(p.onPrimaryContainer),
        // error 系显式给值：旧实现漏设，落到 M3 基线紫红，与任何主题都不搭。
        error = Color(if (dark) 0xFFFFB4A8 else 0xFFB3261E),
        onError = Color(if (dark) 0xFF5F1410 else 0xFFFFFFFF),
        errorContainer = Color(if (dark) 0xFF7A271E else 0xFFF9DEDC),
        onErrorContainer = Color(if (dark) 0xFFFFDAD4 else 0xFF410E0B),
        scrim = Color(if (dark) 0xFF05070A else 0xFF10151D),
        background = Color(p.background), onBackground = Color(p.onBackground),
        surface = Color(p.surface), onSurface = Color(p.onSurface),
        surfaceVariant = Color(p.surfaceVariant), onSurfaceVariant = Color(p.onSurfaceVariant),
        surfaceTint = Color.Transparent,
        outline = Color(ladder.outline.toInt()), outlineVariant = Color(ladder.outlineVariant.toInt()),
        inverseSurface = mix(p.onSurface, p.primary, .08f),
        inverseOnSurface = Color(p.background),
        inversePrimary = Color(dev.yingzhou.app.ui.appearance.appearancePalette(palette, !dark).primary),
        surfaceBright = Color(ladder.bright.toInt()), surfaceDim = Color(ladder.dim.toInt()),
        surfaceContainerLowest = Color(ladder.lowest.toInt()),
        surfaceContainerLow = Color(ladder.low.toInt()),
        surfaceContainer = Color(ladder.container.toInt()),
        surfaceContainerHigh = Color(ladder.high.toInt()),
        surfaceContainerHighest = Color(ladder.highest.toInt()),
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
    // 定时模式：到点自动翻转（应用开着跨过 19:00/07:00 也生效，不必重启）。
    var scheduleTick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    if (appearance.themeMode == "schedule") {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(
                    dev.yingzhou.app.ui.appearance.millisUntilScheduleFlip(System.currentTimeMillis()) + 500)
                scheduleTick++
            }
        }
    }
    val dark = scheduleTick.let {
        dev.yingzhou.app.ui.appearance.appearanceIsDarkAt(
            appearance.themeMode, darkTheme,
            java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY))
    }
    // Selection is read at the app root, so settings/reading never revert to a separate palette.
    // A package's preferred mode does not override the user's automatic/manual day/night setting.
    // Wallpaper config is retained in the store but never displayed: solid
    // background on every page, day/night follows the user's setting only.
    val wallpaper = false
    val surfaceDark = dark
    val colors = remember(selected, surfaceDark, wallpaper, appearance.accent,
        appearance.palette, appearance.customLight, appearance.customDark) {
        val base = yingzhouThemeColorScheme(selected, surfaceDark, wallpaper,
            fallbackPalette = appearance.palette,
            customColors = ThemeColors.decode(
                if (surfaceDark) appearance.customDark else appearance.customLight))
        // 强调色：用户选定后覆盖主色系，主题其余配色保留。
        if (appearance.accent.isBlank()) base else {
            val p = dev.yingzhou.app.ui.appearance.appearancePalette(appearance.accent, surfaceDark)
            // 强调色覆盖后重新校验对比度（浅色琥珀+白字约4.24:1 不达标）。
            val accentPrimary = Color(dev.yingzhou.app.ui.appearance.legibleInk(
                p.primary, base.surface.toArgb().toLong(), 4.6).toInt())
            val accentOnPrimary = Color(dev.yingzhou.app.ui.appearance.legibleInk(
                p.onPrimary, accentPrimary.toArgb().toLong(), 4.6).toInt())
            val accentOnContainer = Color(dev.yingzhou.app.ui.appearance.legibleInk(
                p.onPrimaryContainer, p.primaryContainer, if (surfaceDark) 5.4 else 5.0).toInt())
            base.copy(primary = accentPrimary, onPrimary = accentOnPrimary,
                primaryContainer = Color(p.primaryContainer),
                onPrimaryContainer = accentOnContainer,
                secondary = Color(dev.yingzhou.app.ui.appearance.legibleInk(
                    dev.yingzhou.app.ui.appearance.blendInk(accentPrimary.toArgb().toLong(),
                        base.onSurfaceVariant.toArgb().toLong(), .38f),
                    base.surface.toArgb().toLong(), 4.6).toInt()),
                secondaryContainer = Color(dev.yingzhou.app.ui.appearance.blendInk(
                    base.surfaceVariant.toArgb().toLong(), accentPrimary.toArgb().toLong(),
                    if (surfaceDark) .18f else .14f).toInt()),
                tertiary = accentPrimary, onTertiary = accentOnPrimary,
                tertiaryContainer = Color(p.primaryContainer),
                onTertiaryContainer = accentOnContainer)
        }
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            context.activityOrNull()?.window?.let { window ->
                window.statusBarColor = colors.background.toArgb()
                window.navigationBarColor = colors.background.toArgb()
                // 系统栏图标明暗按实际背景亮度判定：主题把背景改成深色时，
                // 即使处于浅色模式也不能用深色图标（会看不见）。
                val bgLuminance = colors.background.luminance()
                val lightBars = bgLuminance > 0.5f
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = lightBars
                WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = lightBars
            }
        }
    }
    val type = remember(wallpaper, surfaceDark) { yingzhouTypography(wallpaper, surfaceDark) }
    val density = LocalDensity.current
    // 主题字体缩放全 App 生效：以协议默认 0.95 为基准归一，
    // 内置主题（0.95）不改变用户字号。
    val themeFontScale = ((selected?.fontScale ?: 0.95f) / 0.95f).coerceIn(.85f, 1.2f)
    // Preserve Android accessibility scaling; this is a bounded user multiplier, not a replacement.
    val scaledDensity = remember(density, appearance.fontScale, themeFontScale) {
        Density(density.density, density.fontScale * appearance.fontScale * themeFontScale)
    }
    // 主题圆角全 App 生效：以 YzRadius 阶梯为基准整体平移，
    // 无主题（radius=14）时 M3 shapes 与设计令牌逐档相等
    // （8/12/14/18/24），原生 Card/Button/Dialog 与自绘玻璃卡同圆角；
    // 换主题只平移阶梯，不再出现两套圆角并存。
    val radius = (selected?.home?.radiusDp ?: 14).coerceIn(8, 20)
    CompositionLocalProvider(LocalDensity provides scaledDensity,
        LocalThemeDark provides surfaceDark,
        // 液态玻璃关时底栏退回实色极简样式。
        LocalThemeNavigation provides (if (appearance.glassEnabled)
            (selected?.navigation ?: appearance.bottomBarStyle) else "minimal"),
        LocalPanelAlpha provides 1f,
        LocalWallpaperActive provides wallpaper) {
        CompositionLocalProvider(LocalTextStyle provides type.bodyMedium) {
        MaterialTheme(colorScheme = colors, typography = type,
            shapes = yzShapes(radius), content = content)
        }
    }
}

internal fun yingzhouTypography(wallpaperRequested: Boolean, dark: Boolean): Typography {
    val wallpaper = false // no wallpaper behind text: no legibility shadow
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

/**
 * M3 shapes 五档圆角（dp，纯逻辑可单测）：以主题 radius 为基准平移 YzRadius 阶梯。
 * radius=14（无主题默认）时恰为 8/12/14/18/24，与令牌逐档相等。
 */
internal fun yzShapeRadiiDp(radius: Int): List<Int> = listOf(
    (radius - 6).coerceAtLeast(4),
    (radius - 2).coerceAtLeast(6),
    radius,
    radius + 4,
    radius + 10,
)

internal fun yzShapes(radius: Int): Shapes {
    val r = yzShapeRadiiDp(radius)
    return Shapes(
        extraSmall = RoundedCornerShape(r[0].dp),
        small = RoundedCornerShape(r[1].dp),
        medium = RoundedCornerShape(r[2].dp),
        large = RoundedCornerShape(r[3].dp),
        extraLarge = RoundedCornerShape(r[4].dp),
    )
}
