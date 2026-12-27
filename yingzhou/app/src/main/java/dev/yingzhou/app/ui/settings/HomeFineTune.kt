package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.yzPressable

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.home.*
import dev.yingzhou.app.ui.appGlyph
import androidx.compose.ui.semantics.*
import kotlin.math.round

private val captions = mapOf("count" to "数字", "dots" to "圆点", "bar" to "进度条", "none" to "隐藏",
    "start" to "靠左", "center" to "居中", "end" to "靠右", "one" to "一行", "two" to "两行", "three" to "三行",
    "auto" to "自动两行",
    "normal" to "常规", "medium" to "中等", "bold" to "粗体", "bottom" to "右下", "topStart" to "左上",
    "topEnd" to "右上", "below" to "图下", "belowRail" to "分类轨下",
    "aboveRail" to "分类轨上",
    "button" to "筛选按键", "rows" to "维度行", "wrap" to "展开平铺",
    "grid" to "等宽网格", "tiles" to "小图块", "chips" to "小胶囊",
    "ambient" to "片目氛围图", "glow" to "主题光晕",
    "fill" to "填充", "outline" to "描边", "underline" to "短线")

@Composable
internal fun HomeFineTune(section: LayoutSection, spec: HomeLayoutSpec, change: LayoutChange) {
    if (section == LayoutSection.HERO && spec.heroStyle == "none") return
    val keys = remember(section) { section.keys }
    if (keys.isEmpty()) return
    val d = spec.detail
    if (section == LayoutSection.SPACE) StudioNote("宽屏列数用于 600 dp 及以上的网格。")
    if (section == LayoutSection.INK) StudioNote("点色块立即查看效果，点跟随主题可恢复自动配色。")
    if (section == LayoutSection.HERO) StudioNote("轮播间距可为负值。自动轮播设为 0 秒即关闭。")
    keys.forEach { k -> key(k) {
        val f = detailFields.getValue(k)
        fun set(value: Any?, done: Boolean = true) = change(
            spec.copy(id = "custom", detail = d.edit(k, value)), layoutAnchor(k), done)
        val text = d.s(k)
        when {
            f.color -> ColorField(f.label, text, d.has(k)) { set(it) }
            f.choices.isNotEmpty() -> Column {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(f.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton({ set(null) }, enabled = d.has(k)) { Text("重置") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    f.choices.forEach { value -> dev.yingzhou.app.ui.YzChip(captions[value] ?: value, selected = text == value, onClick = { set(value) }) }
                }
            }
            else -> {
                val fallback = when (k) {
                    "cardRadius", "heroRadiusDp" -> spec.radiusDp.toFloat()
                    "coverRatio" -> when (spec.cardStyle) { "square" -> 1f; "landscape" -> 16f/9; else -> 2f/3 }
                    "heroGapDp" -> if (spec.heroStyle in setOf("portrait", "stacked", "deck")) -24f else 8f
                    else -> null
                }
                val v = d.n(k, fallback)
                val step = when {
                    k == "wideColumns" || k == "heroIntervalSec" -> 1.0
                    k == "tagBorderDp" -> .1
                    f.high <= 2.0 -> .01
                    else -> .5
                }
                val number = snapLayoutValue(v, f.low, f.high, step)
                val unit = when {
                    k.endsWith("Sp") -> " sp"
                    k.endsWith("Dp") || k == "cardRadius" -> " dp"
                    k.endsWith("Sec") -> " 秒"
                    else -> ""
                }
                val value = when {
                    !d.has(k) && k in setOf("heroWidth", "coverRatio", "cardOpacity") -> "自适应"
                    k == "heroIntervalSec" && number == 0.0 -> "手动"
                    k.endsWith("Opacity") || k == "heroWidth" || k == "heroDim" -> "${round(number * 100).toInt()}%"
                    else -> number.toString().removeSuffix(".0") + unit
                }
                PreciseRange(f.label, v, f.low, f.high, step, value, { set(null) }, d.has(k)) { n, done -> set(n, done) }
            }
        }
    } }
    if (keys.any { d.has(it) }) TextButton({ change(spec.copy(id = "custom", detail = keys.fold(d) { a, k -> a.edit(k, null) }), section.anchor, true) }) {
        Text("重置本组细调")
    }
}

@Composable
internal fun PreciseRange(label: String, value: Float, low: Double, high: Double, step: Double,
    display: String, reset: () -> Unit, canReset: Boolean = true, change: (Double, Boolean) -> Unit) {
    val v = value.coerceIn(low.toFloat(), high.toFloat())
    var pending by remember(label) { mutableStateOf<Double?>(null) }
    val liveChange by rememberUpdatedState(change)
    fun snap(n: Float) = snapLayoutValue(n, low, high, step)
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(display, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
            IconButton(reset, enabled = canReset) { Icon(appGlyph("refresh"), "重置$label", Modifier.size(18.dp)) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ change(snap((v - step).toFloat()), true) }, enabled = v > low.toFloat()) { Icon(appGlyph("line"), "减小$label", Modifier.size(20.dp)) }
            YzSlider(v, { x -> pending = snap(x); liveChange(requireNotNull(pending), false) },
                Modifier.weight(1f).semantics { contentDescription = label; stateDescription = display },
                valueRange = low.toFloat()..high.toFloat(), onValueChangeFinished = {
                    pending?.let { liveChange(it, true) }; pending = null
                })
            IconButton({ change(snap((v + step).toFloat()), true) }, enabled = v < high.toFloat()) { Icon(appGlyph("add"), "增大$label", Modifier.size(20.dp)) }
        }
    }
}

@Composable
private fun ColorField(label: String, text: String, custom: Boolean, onColor: (String?) -> Unit) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    var code by remember(text) { mutableStateOf(text.removePrefix("#").takeIf { it.length == 6 }.orEmpty()) }
    val valid = code.matches(Regex("[A-F0-9a-f]{6}"))
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = !open },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Box(Modifier.size(22.dp).background(
                if (text.matches(Regex("#[0-9A-Fa-f]{6}")))
                    Color(android.graphics.Color.parseColor(text)) else c.surfaceVariant, CircleShape)
                .border(1.dp, c.outlineVariant, CircleShape))
            Text(if (text == "auto") "跟随主题" else text, style = MaterialTheme.typography.labelLarge)
            Icon(appGlyph(if (open) "collapse" else "expand"), null, Modifier.size(18.dp))
        }
        if (open) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf("FFFFFF", "152335", "118172", "FF965C", "4563C2", "A797FF", "EF6282", "FFDC89").forEach { hex ->
                    Box(Modifier.size(48.dp).yzPressable(onClick = { onColor("#$hex") }, pressedScale = .92f, onClickLabel = "使用 #$hex").padding(6.dp)
                        .background(Color(android.graphics.Color.parseColor("#$hex")), CircleShape).border(
                            if (text.equals("#$hex", true)) 3.dp else 1.dp, if (text.equals("#$hex", true)) c.primary else c.outlineVariant, CircleShape))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(code, { input ->
                    val filtered = input.trim().removePrefix("#").uppercase().take(6)
                    code = filtered
                    if (filtered.matches(Regex("[0-9A-F]{6}"))) onColor("#$filtered")
                }, Modifier.weight(1f), label = { Text("RGB 色值") }, singleLine = true,
                    prefix = { Text("#") }, isError = code.isNotEmpty() && !valid, colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
                TextButton({ code = ""; onColor(null) }, enabled = custom || code.isNotEmpty()) { Text("跟随主题") }
            }
        }
    }
}
