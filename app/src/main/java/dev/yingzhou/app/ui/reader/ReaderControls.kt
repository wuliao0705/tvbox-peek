package dev.yingzhou.app.ui.reader


import dev.yingzhou.app.ui.YzSlider

import dev.yingzhou.app.ui.YzSwitch

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import dev.yingzhou.app.reader.ReaderProgressStore

/** Every paper has a paired day/night palette, independent of the app theme. */
internal fun readerPalette(theme: Int): ColorScheme {
    if (theme == -1) return darkColorScheme(
        primary = Color(0xFFF2C572), onPrimary = Color(0xFF2A1C05),
        primaryContainer = Color(0xFF4A3410), onPrimaryContainer = Color(0xFFFFE3B3),
        background = Color(0xFF070B12), onBackground = Color(0xFFF0F3F8),
        surface = Color(0xFF101826), onSurface = Color(0xFFF0F3F8),
        surfaceContainer = Color(0xFF101826), surfaceContainerHigh = Color(0xFF1B2636),
        onSurfaceVariant = Color(0xFFB8C4D4), outlineVariant = Color(0xFF2E3D52))
    val (bg, fg) = readerColors(theme)
    val dark = dev.yingzhou.app.reader.InkReaderRules.night(theme)
    val paper = theme in setOf(3, 6, 8, 9, 10, 11)
    val primary = when (theme) {
        8, 9 -> if (dark) Color(0xFFA8C69A) else Color(0xFF3E6B34) // 竹影
        10, 11 -> if (dark) Color(0xFFFFB59A) else Color(0xFFD94F2B) // 柿染
        else -> if (paper) if (dark) Color(0xFFE6B59B) else Color(0xFF8C382B)
            else if (dark) Color(0xFFB5D2FF) else Color(0xFF214F7C)
    }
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
    8 -> Color(0xFFE6EDD8) to Color(0xFF2E3B2A) // 竹影·日
    9 -> Color(0xFF1C261C) to Color(0xFFD8E4CC) // 竹影·夜
    10 -> Color(0xFFFFF6EC) to Color(0xFF3A2A22) // 柿染·日
    11 -> Color(0xFF2A1E18) to Color(0xFFF0DCC8) // 柿染·夜
    else -> Color(0xFFF7FAFF) to Color(0xFF202F42)
}

/** Preview locally; do not throw away the measured chapter on every drag event. */
@Composable
internal fun ReaderFontSlider(size: Float, onSize: (Float) -> Unit) {
    var preview by remember(size) { mutableFloatStateOf(size) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("字号", style = MaterialTheme.typography.labelMedium)
        YzSlider(preview, { preview = it }, Modifier.weight(1f).padding(horizontal = 8.dp),
            valueRange = 14f..40f, steps = 25, onValueChangeFinished = { onSize(preview) })
        Text(preview.roundToInt().toString(), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ValueSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    format: (Float) -> String, onDone: (Float) -> Unit) {
    var preview by remember(value) { mutableFloatStateOf(value) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(64.dp), style = MaterialTheme.typography.bodyLarge)
        YzSlider(preview, { preview = it }, Modifier.weight(1f).padding(horizontal = 6.dp),
            valueRange = range, onValueChangeFinished = { onDone(preview) })
        Text(format(preview), Modifier.width(52.dp), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ChipRow(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            ReaderChoiceChip(label, selected = index == selected, onClick = { onPick(index) })
        }
    }
}

/** 原生排版面板：字号/字距/行距/段距、翻页模式与速度、粗细、字体/缩进/边距/信息、共用布局、主题圆钮。 */
@Composable
internal fun ReaderTypesettingPanel(settings: ReaderProgressStore.Settings, images: Boolean,
    textPaged: Boolean, onTextMode: (Boolean) -> Unit, onChange: (ReaderProgressStore.Settings) -> Unit,
    onClose: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxHeight(.88f).widthIn(max = 640.dp).fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 22.dp).navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (images) "图集阅读方式" else "界面排版", Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            IconButton(onClick = onClose) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭") }
        }
        if (images) {
            Spacer(Modifier.height(10.dp))
            ChipRow(listOf("竖向长条", "左右翻页"), if (settings.horizontal) 1 else 0) {
                onChange(settings.copy(horizontal = it == 1))
            }
            Text("点图片中间可显示或收起控制条；双指缩放、放大后拖动查看。",
                Modifier.padding(top = 14.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            Spacer(Modifier.height(26.dp)); return@Column
        }
        // 阅读方向放最前：上下滚动与左右翻页的切换不要埋在滑杆下面。
        ReaderSectionHeader("阅读方向与翻页方式", "上下滚动或左右翻页，立即生效")
        Spacer(Modifier.height(6.dp))
        ChipRow(dev.yingzhou.app.reader.ReaderPageMode.entries.map { it.label },
            settings.mode.ordinal) { index ->
            val mode = dev.yingzhou.app.reader.ReaderPageMode.entries[index]
            onTextMode(mode.paged)
            onChange(settings.copy(pageMode = mode.name))
        }
        Spacer(Modifier.height(12.dp))
        // 数值滑杆（实时预览、松手持久化并重排）
        ValueSlider("字号", settings.size, 14f..40f, { it.roundToInt().toString() }) { onChange(settings.copy(size = it)) }
        ValueSlider("字距", settings.letterSpacing, -0.05f..0.3f, { "%.2f".format(it) }) { onChange(settings.copy(letterSpacing = it)) }
        ValueSlider("行距", settings.spacing, 1.0f..2.8f, { "%.1f".format(it) }) { onChange(settings.copy(spacing = it)) }
        ValueSlider("段距", settings.paragraphSpacing, 0f..2f, { "%.1f".format(it) }) { onChange(settings.copy(paragraphSpacing = it)) }
        Spacer(Modifier.height(12.dp))
        ReaderSectionHeader("翻页动画速度")
        Spacer(Modifier.height(6.dp))
        ChipRow(dev.yingzhou.app.reader.ReaderPageSpeed.entries.map { it.label },
            settings.speed.ordinal) { index ->
            onChange(settings.copy(pageSpeed = dev.yingzhou.app.reader.ReaderPageSpeed.entries[index].name))
        }
        Spacer(Modifier.height(8.dp))
        ValueSlider("字体粗细", settings.fontWeight.toFloat(), 100f..900f, { it.roundToInt().toString() }) {
            onChange(settings.copy(fontWeight = it.roundToInt()))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("字体" to settings.serif, "信息" to settings.infoVisible).forEach { (label, on) ->
                ReaderChoiceChip(if (label == "字体") (if (settings.serif) "字体·宋体" else "字体·黑体") else "信息", selected = on, onClick = {
                    onChange(if (label == "字体") settings.copy(serif = !settings.serif)
                        else settings.copy(infoVisible = !settings.infoVisible))
                })
            }
        }
        ValueSlider("缩进", settings.indent, 0f..4f, { "%.1f字".format(it) }) { onChange(settings.copy(indent = it)) }
        ValueSlider("边距", settings.marginDp, -12f..48f, { "${it.roundToInt()}dp" }) { onChange(settings.copy(marginDp = it)) }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(value = settings.sharedLayout, role = Role.Switch,
            onValueChange = { onChange(settings.copy(sharedLayout = it)) }).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("共用布局", style = MaterialTheme.typography.bodyLarge)
                Text(if (settings.sharedLayout) "所有书共用这套排版" else "只对当前这本书生效",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            YzSwitch(checked = settings.sharedLayout, onCheckedChange = null)
        }
        Spacer(Modifier.height(10.dp))
        ReaderSectionHeader("主题", "纸色与墨色成对切换")
        Spacer(Modifier.height(8.dp))
        ReaderThemePresets(settings, onChange)
        Text("窗口大小变化时，会按当前原文位置重新排版。",
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
        Spacer(Modifier.height(26.dp))
    }
}

/** 主题圆钮：暖笺/月白/柿染/雾青/竹影/素笺，日夜自动配对。 */
@Composable
internal fun ReaderThemePresets(settings: ReaderProgressStore.Settings,
    onChange: (ReaderProgressStore.Settings) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val night = dev.yingzhou.app.reader.InkReaderRules.night(settings.theme)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        dev.yingzhou.app.reader.ReaderUpgradeRules.themePresets.forEach { preset ->
            val target = if (night) preset.night else preset.day
            val selected = settings.theme == target
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.widthIn(min = 56.dp).heightIn(min = 56.dp)
                    .semantics { this.selected = selected }
                    .clickable(role = Role.RadioButton) { onChange(settings.copy(theme = target)) }
                    .padding(vertical = 4.dp)) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(readerColors(target).first)
                    .then(if (selected) Modifier.background(colors.primary.copy(alpha = .18f)) else Modifier),
                    contentAlignment = Alignment.Center) {
                    Text(if (selected) "✓" else preset.name.take(1), color = readerColors(target).second,
                        fontWeight = FontWeight.Bold)
                }
                Text(readerChoiceLabel(preset.name, selected), Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium,
                    color = if (selected) colors.primary else colors.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun ReaderThemePanel(settings: ReaderProgressStore.Settings,
    onChange: (ReaderProgressStore.Settings) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val night = dev.yingzhou.app.reader.InkReaderRules.night(settings.theme)
    val families = listOf("月白", "雾青", "素笺", "暖笺", "竹影", "柿染")
    val family = when (settings.theme) { 1, 5 -> 1; 7, 2 -> 2; 3, 6 -> 3; 8, 9 -> 4; 10, 11 -> 5; else -> 0 }
    val dayThemes = listOf(0, 5, 7, 3, 8, 10)
    val nightThemes = listOf(4, 1, 2, 6, 9, 11)
    Column(Modifier.fillMaxHeight(.85f).widthIn(max = 640.dp).fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp).navigationBarsPadding()) {
        Text("阅读主题", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text("只改变正文的纸色与墨色。", style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant)
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(false to "日间", true to "夜间").forEach { (dark, label) ->
                val selected = night == dark
                val nextTheme = when (settings.theme) {
                    0 -> 4; 4 -> 0; 1 -> 5; 5 -> 1; 3 -> 6; 6 -> 3; 2 -> 7; 7 -> 2
                    8 -> 9; 9 -> 8; 10 -> 11; 11 -> 10
                    else -> 4
                }
                Surface(onClick = { if (dark != night) onChange(settings.copy(theme = nextTheme)) },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(18.dp),
                    color = if (selected) colors.primary else colors.surfaceContainerLow,
                    border = androidx.compose.foundation.BorderStroke(if (selected) 1.5.dp else 1.dp,
                        if (selected) colors.primary else colors.outlineVariant)) {
                    Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(if (dark) dev.yingzhou.app.ui.appGlyph("moon") else dev.yingzhou.app.ui.appGlyph("sun"), null,
                            tint = if (selected) colors.onPrimary else colors.onSurfaceVariant)
                        Text(readerChoiceLabel(label, selected), fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) colors.onPrimary else colors.onSurface)
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        ReaderSectionHeader("纸张", "点选即换，日夜配对保留")
        Spacer(Modifier.height(10.dp))
        families.forEachIndexed { index, name ->
            val selected = family == index
            val target = (if (night) nightThemes else dayThemes)[index]
            Surface(onClick = { onChange(settings.copy(theme = target)) },
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card), color = if (selected) colors.primary
                    else colors.surfaceContainerLow,
                border = androidx.compose.foundation.BorderStroke(if (selected) 1.5.dp else 1.dp,
                    if (selected) colors.primary else colors.outlineVariant)) {
                Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(38.dp).clip(CircleShape).background(readerColors(target).first),
                        contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Canvas(Modifier.size(14.dp)) {
                            drawCircle(readerColors(target).second)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(readerChoiceLabel(name, selected), style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) colors.onPrimary else colors.onSurface,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        Text(if (night) "夜读配色" else "日读配色", style = MaterialTheme.typography.labelSmall,
                            color = if (selected) colors.onPrimary.copy(alpha = .85f) else colors.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
    }
}
