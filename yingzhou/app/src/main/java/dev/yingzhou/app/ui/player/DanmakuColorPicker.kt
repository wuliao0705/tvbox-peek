package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.player.DEFAULT_GRADIENT_END
import dev.yingzhou.app.player.DEFAULT_GRADIENT_START
import dev.yingzhou.app.player.DanmakuInk
import dev.yingzhou.app.player.PlaybackDisplayOptions
import kotlin.math.roundToInt

private val solidPresets = listOf(-1, 0xFFFFD479.toInt(), 0xFF8FE5D1.toInt(), 0xFFBFC6FF.toInt(), 0xFFFFA7C4.toInt())
private val gradientPresets = listOf(
    DEFAULT_GRADIENT_START to DEFAULT_GRADIENT_END,
    0xFFFFDE80.toInt() to 0xFFFF789E.toInt(),
    0xFFFFABED.toInt() to 0xFFA595FF.toInt(),
    0xFF98FF98.toInt() to 0xFF49CCFF.toInt(),
)

private fun hex(color: Int) = "#%06X".format(color and 0xFFFFFF)

@Composable
internal fun DanmakuColorPicker(o: PlaybackDisplayOptions, change: (PlaybackDisplayOptions) -> Unit) {
    var editEnd by rememberSaveable { mutableStateOf(false) }
    val gradient = o.danmakuGradient
    val current = when {
        !gradient -> o.danmakuColor
        editEnd -> o.danmakuGradientEnd
        else -> o.danmakuGradientStart
    } or 0xFF000000.toInt()
    val setColor: (Int) -> Unit = { color ->
        if (color != current) change(when {
            !gradient -> o.copy(danmakuColor = color)
            editEnd -> o.copy(danmakuGradientEnd = color)
            else -> o.copy(danmakuGradientStart = color)
        })
    }

    // The surrounding function panel owns vertical scrolling, including in landscape.
    val choices: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ColorChoice("纯色", !gradient) { change(o.copy(danmakuGradient = false)) }
                ColorChoice("双色渐变", gradient) { change(o.copy(danmakuGradient = true)) }
            }
            if (gradient) {
                Row(Modifier.fillMaxWidth().selectableGroup()) {
                    gradientPresets.forEach { (start, end) ->
                        Preset("渐变预设 ${hex(start)} 到 ${hex(end)}",
                            Brush.horizontalGradient(listOf(Color(start), Color(end))),
                            start == o.danmakuGradientStart && end == o.danmakuGradientEnd) {
                            change(o.copy(danmakuGradientStart = start, danmakuGradientEnd = end))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorChoice("起点", !editEnd, o.danmakuGradientStart) { editEnd = false }
                    ColorChoice("终点", editEnd, o.danmakuGradientEnd) { editEnd = true }
                }
            }
            ColorPreview(o)
        }
    }
    val editor: @Composable () -> Unit = {
        Column {
            val target = if (!gradient) "纯色" else if (editEnd) "终点" else "起点"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("调节$target", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                ColorDot(current)
                Text(hex(current), style = MaterialTheme.typography.labelLarge)
            }
            Row(Modifier.fillMaxWidth().selectableGroup()) {
                solidPresets.forEach { color ->
                    Preset("$target 预设 ${hex(color)}", SolidColor(Color(color)), current == color) { setColor(color) }
                }
            }
            ChannelSlider("红", current, 16, setColor)
            ChannelSlider("绿", current, 8, setColor)
            ChannelSlider("蓝", current, 0, setColor)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 496.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f)) { choices() }
                Box(Modifier.weight(1f)) { editor() }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                choices()
                editor()
            }
        }
    }
}

@Composable
private fun RowScope.ColorChoice(label: String, selected: Boolean, color: Int? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    // 优化53：选中实心主色+✓，与全内页单选语言一致（旧浅底描边）。
    Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
        .background(if (selected) colors.primary else colors.surfaceVariant)
        .selectable(selected, role = Role.RadioButton, onClick = onClick).padding(4.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (selected) Text("✓ ", style = MaterialTheme.typography.labelLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            color = colors.onPrimary)
        if (color != null) ColorDot(color)
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold
                else androidx.compose.ui.text.font.FontWeight.Normal,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
    }
}

@Composable
private fun ColorDot(color: Int) {
    Box(Modifier.padding(end = 6.dp).size(18.dp).background(Color(color or 0xFF000000.toInt()), CircleShape)
        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
}

@Composable
private fun RowScope.Preset(label: String, brush: Brush, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.weight(1f).height(48.dp).clip(MaterialTheme.shapes.small)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        val shape = if (brush is SolidColor) CircleShape else MaterialTheme.shapes.small
        val width = if (brush is SolidColor) Modifier.width(38.dp) else Modifier.fillMaxWidth().padding(horizontal = 3.dp)
        Box(width.height(38.dp).border(if (selected) 3.dp else 1.dp,
            if (selected) colors.primary else colors.outline, shape).padding(4.dp).background(brush, shape),
            contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(20.dp).clip(CircleShape)
                .background(colors.primary), contentAlignment = Alignment.Center) {
                Text("✓", color = colors.onPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ChannelSlider(label: String, color: Int, shift: Int, setColor: (Int) -> Unit) {
    val value = (color ushr shift) and 255
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        YzSlider(value = value.toFloat(), valueRange = 0f..255f,
            modifier = Modifier.weight(1f).semantics { contentDescription = "${label}色通道" },
            onValueChange = {
                val channel = it.roundToInt().coerceIn(0, 255)
                setColor((color and (255 shl shift).inv()) or (channel shl shift))
            })
        Text(value.toString(), Modifier.widthIn(min = 28.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ColorPreview(o: PlaybackDisplayOptions) {
    val ink = remember { DanmakuInk() }
    val sample = "映舟弹幕预览"
    Canvas(Modifier.fillMaxWidth().height(60.dp).clip(MaterialTheme.shapes.medium)
        .background(Color(0xFF243143)).semantics { contentDescription = sample }) {
        val px = o.danmakuTextSp.sp.toPx().coerceAtMost(size.height / 1.4f)
        ink.size(px)
        val available = (size.width - 16.dp.toPx()).coerceAtLeast(1f)
        val measured = ink.measure(sample)
        if (measured > available) ink.size(px * available / measured)
        val width = ink.measure(sample)
        ink.draw(drawContext.canvas.nativeCanvas, sample, (size.width - width) / 2f,
            center.y + ink.centerBaseline(), -1, ink.gradient(width, o), o)
    }
}
