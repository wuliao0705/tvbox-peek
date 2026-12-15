package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.yingzhou.app.reader.ReaderProgressStore

/** Every paper has a paired day/night palette, independent of the app theme. */
internal fun readerPalette(theme: Int): ColorScheme {
    if (theme == -1) return darkColorScheme(background = Color(0xFF080F19), onBackground = Color(0xFFE8EFF8), surface = Color(0xFF142234))
    val (bg, fg) = readerColors(theme)
    val dark = dev.yingzhou.app.reader.InkReaderRules.night(theme)
    val paper = theme == 3 || theme == 6
    val primary = if (paper) if (dark) Color(0xFFE6B59B) else Color(0xFF8C382B)
        else if (dark) Color(0xFFB5D2FF) else Color(0xFF214F7C)
    val container = if (paper) if (dark) Color(0xFF4F3A30) else Color(0xFFF0D7C7)
        else if (dark) Color(0xFF263D57) else Color(0xFFDAE9FA)
    val onContainer = if (dark) fg else if (paper) Color(0xFF5F2C20) else Color(0xFF163E70)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(primary = primary, onPrimary = if (dark) Color(0xFF1B2431) else Color.White,
        primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = primary, secondaryContainer = container, onSecondaryContainer = onContainer,
        tertiary = primary, background = bg, onBackground = fg, surface = bg, onSurface = fg,
        surfaceVariant = container.copy(alpha = 1f), onSurfaceVariant = fg.copy(alpha = .78f),
        surfaceContainer = bg, surfaceContainerLow = bg, surfaceContainerHigh = container,
        surfaceContainerHighest = container, outline = fg.copy(alpha = .5f), outlineVariant = fg.copy(alpha = .22f))
}

internal fun readerColors(theme: Int): Pair<Color, Color> = when (theme) {
    1 -> Color(0xFF1B2635) to Color(0xFFE2E9F1)
    2 -> Color(0xFF0C1420) to Color(0xFFBECBDC)
    3 -> Color(0xFFEEDFC4) to Color(0xFF322B24)
    4 -> Color(0xFF111F31) to Color(0xFFD8E5F4)
    5 -> Color(0xFFDCE6EF) to Color(0xFF273647)
    6 -> Color(0xFF28231E) to Color(0xFFE6D6BE)
    7 -> Color(0xFFEFEFEB) to Color(0xFF2C3137)
    else -> Color(0xFFF7FAFF) to Color(0xFF202F42)
}

/** Preview locally; do not throw away the measured chapter on every drag event. */
@Composable
internal fun ReaderFontSlider(size: Float, onSize: (Float) -> Unit) {
    var preview by remember(size) { mutableFloatStateOf(size) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("字号", style = MaterialTheme.typography.labelMedium)
        Slider(preview, { preview = it }, Modifier.weight(1f).padding(horizontal = 8.dp),
            valueRange = 14f..34f, steps = 19, onValueChangeFinished = { onSize(preview) })
        Text(preview.roundToInt().toString(), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ReaderTypesettingPanel(settings: ReaderProgressStore.Settings, images: Boolean,
    textPaged: Boolean, onTextMode: (Boolean) -> Unit, onChange: (ReaderProgressStore.Settings) -> Unit) {
    Column(Modifier.fillMaxHeight(.85f).verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp).navigationBarsPadding()) {
        Text(if (images) "图集阅读方式" else "正文排版", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(if (images) "选择浏览方向。" else "按自己的节奏设置阅读节奏与字体。",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))
        Text("阅读方式", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val horizontal = if (images) settings.horizontal else textPaged
            FilterChip(selected = !horizontal,
                onClick = { if (images) onChange(settings.copy(horizontal = false)) else onTextMode(false) },
                label = { Text(if (images) "竖向长条" else "上下滚动") })
            FilterChip(selected = horizontal,
                onClick = { if (images) onChange(settings.copy(horizontal = true)) else onTextMode(true) },
                label = { Text("左右翻页") })
        }
        if (!images) {
            Spacer(Modifier.height(18.dp))
            Text("文字", style = MaterialTheme.typography.titleSmall)
            ReaderFontSlider(settings.size) { onChange(settings.copy(size = it)) }
            var spacing by remember(settings.spacing) { mutableFloatStateOf(settings.spacing) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("行距", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text("${"%.1f".format(spacing)} 倍", style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary)
            }
            Slider(spacing, { spacing = it }, valueRange = 1.2f..2.5f,
                onValueChangeFinished = { onChange(settings.copy(spacing = spacing)) })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilterChip(selected = settings.serif, onClick = { onChange(settings.copy(serif = true)) },
                    label = { Text("宋体 · 衬线") }, modifier = Modifier.weight(1f))
                FilterChip(selected = !settings.serif, onClick = { onChange(settings.copy(serif = false)) },
                    label = { Text("黑体 · 无衬线") }, modifier = Modifier.weight(1f))
            }
            Text("窗口大小变化时，会按当前原文位置重新排版。",
                Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Text("点图片中间可显示或收起控制条；双指缩放、放大后拖动查看，轻点“复位”恢复。",
            Modifier.padding(top = 18.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
internal fun ReaderThemePanel(settings: ReaderProgressStore.Settings,
    onChange: (ReaderProgressStore.Settings) -> Unit, wallpaperAvailable: Boolean,
    useWallpaper: Boolean, onWallpaper: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val night = dev.yingzhou.app.reader.InkReaderRules.night(settings.theme)
    val families = listOf("蓝白", "蓝灰", "素色", "纸色")
    val family = when (settings.theme) { 1, 5 -> 1; 7, 2 -> 2; 3, 6 -> 3; else -> 0 }
    val dayThemes = listOf(0, 5, 7, 3)
    val nightThemes = listOf(4, 1, 2, 6)
    Column(Modifier.fillMaxHeight(.85f).verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp).navigationBarsPadding()) {
        Text("阅读主题", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("只改变正文的纸色与墨色。", style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant)
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(false to "日间", true to "夜间").forEach { (dark, label) ->
                val selected = night == dark
                val nextTheme = when (settings.theme) {
                    0 -> 4; 4 -> 0; 1 -> 5; 5 -> 1; 3 -> 6; 6 -> 3; 2 -> 7; 7 -> 2
                    else -> 4
                }
                Surface(onClick = { if (dark != night) onChange(settings.copy(theme = nextTheme)) },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp),
                    color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(if (selected) 1.5.dp else 1.dp,
                        if (selected) colors.primary else colors.outlineVariant)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(if (dark) dev.yingzhou.app.ui.appGlyph("moon") else dev.yingzhou.app.ui.appGlyph("sun"), null,
                            tint = if (selected) colors.primary else colors.onSurfaceVariant)
                        Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) colors.onPrimaryContainer else colors.onSurface)
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Text("纸张", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(10.dp))
        families.forEachIndexed { index, name ->
            val selected = family == index
            val target = (if (night) nightThemes else dayThemes)[index]
            Surface(onClick = { onChange(settings.copy(theme = target)) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                shape = RoundedCornerShape(16.dp), color = if (selected) colors.primaryContainer
                    else colors.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(if (selected) 1.5.dp else 1.dp,
                    if (selected) colors.primary else colors.outlineVariant)) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(readerColors(target).first),
                        contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Canvas(Modifier.size(14.dp)) {
                            drawCircle(readerColors(target).second)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(name, style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        Text(if (night) "夜读配色" else "日读配色", style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant)
                    }
                    RadioButton(selected = selected, onClick = { onChange(settings.copy(theme = target)) })
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
        val checked = wallpaperAvailable && useWallpaper
        Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = wallpaperAvailable,
            role = Role.Switch, onValueChange = onWallpaper).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(dev.yingzhou.app.ui.appGlyph("image"), null, tint = colors.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("沿用应用壁纸", style = MaterialTheme.typography.bodyLarge)
                Text(if (wallpaperAvailable) "作为阅读背景" else "请先在应用外观中设置壁纸",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = wallpaperAvailable)
        }
        Spacer(Modifier.height(22.dp))
    }
}
