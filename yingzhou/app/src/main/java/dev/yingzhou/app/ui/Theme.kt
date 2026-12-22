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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Navigation and day/night mode are shared by every destination, including home previews. */
internal val LocalThemeNavigation = compositionLocalOf { "liquid" }
internal val LocalThemeDark = compositionLocalOf { false }

/**
 * 主题根真正用到的外观字段投影（2026-12-23 卡顿审计 P1-1）：根此前
 * collect 整个 AppearanceState，壁纸/隐藏导航/防剧透等无关字段一变
 * 就全树重组。投影 + distinct 后只有这些字段变化才重算主题。
 * 新增主题输入字段时必须同步加进这里，否则改了不生效。
 */
private data class ThemeAppearanceInputs(
    val themeMode: String,
    val palette: String,
    val fontScale: Float,
    val bottomBarStyle: String,
    val customLight: String,
    val customDark: String,
    val accent: String,
    val glassEnabled: Boolean,
)

private fun dev.yingzhou.app.ui.appearance.AppearanceState.toThemeInputs() =
    ThemeAppearanceInputs(
        themeMode = themeMode, palette = palette, fontScale = fontScale,
        bottomBarStyle = bottomBarStyle, customLight = customLight,
        customDark = customDark, accent = accent, glassEnabled = glassEnabled,
    )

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

/**
 * 强调色全局令牌：用户选定后覆盖主色系，主题其余配色保留。
 * 根主题与首页/外观页的 HomePresentation 共用同一函数——此前后者
 * 重算配色时漏掉强调色，导致设置页变色、外观个性化页与首页不变。
 */
internal fun applyAccentColorScheme(
    base: androidx.compose.material3.ColorScheme, accent: String, dark: Boolean,
): androidx.compose.material3.ColorScheme {
    if (accent.isBlank()) return base
    val p = dev.yingzhou.app.ui.appearance.appearancePalette(accent, dark)
    // 强调色覆盖后重新校验对比度（浅色琥珀+白字约4.24:1 不达标）。
    val accentPrimary = Color(dev.yingzhou.app.ui.appearance.legibleInk(
        p.primary, base.surface.toArgb().toLong(), 4.6).toInt())
    val accentOnPrimary = Color(dev.yingzhou.app.ui.appearance.legibleInk(
        p.onPrimary, accentPrimary.toArgb().toLong(), 4.6).toInt())
    val accentOnContainer = Color(dev.yingzhou.app.ui.appearance.legibleInk(
        p.onPrimaryContainer, p.primaryContainer, if (dark) 5.4 else 5.0).toInt())
    return base.copy(primary = accentPrimary, onPrimary = accentOnPrimary,
        primaryContainer = Color(p.primaryContainer),
        onPrimaryContainer = accentOnContainer,
        secondary = Color(dev.yingzhou.app.ui.appearance.legibleInk(
            dev.yingzhou.app.ui.appearance.blendInk(accentPrimary.toArgb().toLong(),
                base.onSurfaceVariant.toArgb().toLong(), .38f),
            base.surface.toArgb().toLong(), 4.6).toInt()),
        secondaryContainer = Color(dev.yingzhou.app.ui.appearance.blendInk(
            base.surfaceVariant.toArgb().toLong(), accentPrimary.toArgb().toLong(),
            if (dark) .18f else .14f).toInt()),
        tertiary = accentPrimary, onTertiary = accentOnPrimary,
        tertiaryContainer = Color(p.primaryContainer),
        onTertiaryContainer = accentOnContainer,
        // 开关/选中态/底栏高亮等 M3 组件还读 surfaceTint 与 inversePrimary。
        surfaceTint = accentPrimary,
        inversePrimary = Color(
            dev.yingzhou.app.ui.appearance.appearancePalette(accent, !dark).primary))
}

@Composable
fun YingzhouTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val appearanceStore = remember(context) { AppearanceStore.get(context) }
    val appearance by remember(appearanceStore) {
        appearanceStore.state
            .map { it.toThemeInputs() }
            .distinctUntilChanged()
    }.collectAsState(initial = appearanceStore.state.value.toThemeInputs())
    val themeLibrary = remember(context) { ThemeLibrary.get(context) }
    val selected by remember(themeLibrary) {
        themeLibrary.state
            .map { s -> s.themes.firstOrNull { it.key == s.active }?.manifest }
            .distinctUntilChanged()
    }.collectAsState(
        initial = themeLibrary.state.value.let { s ->
            s.themes.firstOrNull { it.key == s.active }?.manifest
        })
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
        applyAccentColorScheme(base, appearance.accent, surfaceDark)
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
    // 优化26-B：三乘数复合封顶（A11yPolicy.effectiveFontScale），系统大字号
    // 不被 App/主题再叠一层撑爆固定高布局；系统档本身永不被压低。
    val scaledDensity = remember(density, appearance.fontScale, themeFontScale) {
        Density(density.density, dev.yingzhou.app.gapfix.A11yPolicy.effectiveFontScale(
            density.fontScale, appearance.fontScale, themeFontScale))
    }
    // 主题圆角全 App 生效：以 YzRadius 阶梯为基准整体平移，
    // M3 shapes 五档全船头化（见 yzShapes），原生 Card/Dialog
    // 与自绘玻璃卡同签名形；换主题只平移基准，不出现两套形状并存。
    val radius = (selected?.home?.radiusDp ?: 14).coerceIn(8, 20)
    CompositionLocalProvider(LocalDensity provides scaledDensity,
        LocalThemeDark provides surfaceDark,
        // 液态玻璃关时底栏退回实色极简样式。
        LocalThemeNavigation provides (if (appearance.glassEnabled)
            (selected?.navigation ?: appearance.bottomBarStyle) else "minimal"),
        LocalPanelAlpha provides 1f,
        LocalWallpaperActive provides wallpaper) {
        CompositionLocalProvider(LocalTextStyle provides type.bodyMedium) {
        // 优化17：shapes 缓存。此前每次主题根重组都新建 Shapes 实例，
        // 读 shapes 的 M3 组件全树跟着重组（外观状态一发射就全页抖一下）。
        val shapes = remember(radius) { yzShapes(radius) }
        MaterialTheme(colorScheme = colors, typography = type,
            shapes = shapes, content = content)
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
        // 夜航排版：display 加大加粗负字距（超大标题是签名），标题档同步收紧字距，
        // 标签档反向拉开字距（眉题/编号的大写宽字距小字靠它）。
        // 层级：36/32/27 -> 标题 25/22/20/19/16/14.5 -> 正文 15/13.5/12.5 -> 标签 13/11.5/11。
        displayLarge = base.displayLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 36.sp, lineHeight = 41.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold, letterSpacing = (-0.9).sp),
        displayMedium = base.displayMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 32.sp, lineHeight = 37.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold, letterSpacing = (-0.8).sp),
        displaySmall = base.displaySmall.copy(fontFamily = family, shadow = textShadow, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold, letterSpacing = (-0.6).sp),
        headlineLarge = base.headlineLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 25.sp, lineHeight = 31.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = base.headlineMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineSmall = base.headlineSmall.copy(fontFamily = family, shadow = textShadow, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-0.3).sp),
        titleLarge = base.titleLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-0.25).sp),
        titleMedium = base.titleMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-0.15).sp),
        titleSmall = base.titleSmall.copy(fontFamily = family, shadow = textShadow, fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = (-0.1).sp),
        bodyLarge = base.bodyLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 15.sp, lineHeight = 22.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 13.5.sp, lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(fontFamily = family, shadow = textShadow, fontSize = 12.5.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontFamily = family, shadow = textShadow, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = .2.sp),
        labelMedium = base.labelMedium.copy(fontFamily = family, shadow = textShadow, fontSize = 11.5.sp, lineHeight = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = .5.sp),
        labelSmall = base.labelSmall.copy(fontFamily = family, shadow = textShadow, fontSize = 11.sp, lineHeight = 15.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = .4.sp),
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

/**
 * M3 shapes 船头化：五档全切 prow 不对称圆角（左上大、右下小切），
 * 原生 Card/Dialog/Menu/TextField 与自绘玻璃卡同签名形；
 * 主题 radius 只平移基准档，不改变不对称比例。
 */
internal fun yzShapes(radius: Int): Shapes {
    val r = yzShapeRadiiDp(radius)
    fun prow(base: Int) = RoundedCornerShape(
        topStart = (base + 6).dp, topEnd = (base * .55f).dp,
        bottomEnd = (base * .32f).coerceAtLeast(3f).dp,
        bottomStart = (base * .82f).dp)
    return Shapes(
        extraSmall = prow(r[0]),
        small = prow(r[1]),
        medium = prow(r[2]),
        large = prow(r[3]),
        extraLarge = prow(r[4]),
    )
}
