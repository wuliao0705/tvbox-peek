package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.yingzhou.app.player.PlaybackDisplayOptions

@Composable
internal fun DanmakuSettings(o: PlaybackDisplayOptions, change: (PlaybackDisplayOptions) -> Unit, shortDrama: Boolean = false,
    // 播放页传真开关路径（可见提示+无弹幕时当场重载）；短剧等未传处回退翻开关。
    onToggleDanmaku: (() -> Unit)? = null) {
    // 优化53：弹幕组内再分 显示/样式/类型与过滤 三小节，
    // 与功能面板分组头同层级语言，长列表可扫读定位。
    DanmakuSubhead("显示")
    FunctionToggle("显示弹幕", o.showDanmaku, {
        if (onToggleDanmaku != null) onToggleDanmaku()
        else change(o.copy(showDanmaku = it)) })
    if (!shortDrama) Text("弹幕是滚动评论，与视频字幕轨道分开控制。", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    // 优化22吸收（弹幕密度区域预设）：常用高度一键档，滑杆保留微调。
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("顶部 1/4" to .25f, "半屏" to .5f, "3/4 屏" to .75f, "全屏" to 1f)
            .forEach { (label, area) ->
                YzChip(label, selected = kotlin.math.abs(o.danmakuArea - area) < .01f,
                    modifier = Modifier.weight(1f),
                    onClick = { change(o.copy(danmakuArea = area)) })
            }
    }
    ValueSlider("显示高度", "${(o.danmakuArea * 100).toInt()}%", o.danmakuArea, .15f..1f) { change(o.copy(danmakuArea = it)) }
    ValueSlider("文字大小", "${o.danmakuTextSp.toInt()} sp", o.danmakuTextSp, 10f..36f) { change(o.copy(danmakuTextSp = it)) }
    ValueSlider("透明度", "${(o.danmakuOpacity * 100).toInt()}%", o.danmakuOpacity, .1f..1f) { change(o.copy(danmakuOpacity = it)) }
    ValueSlider("移动速度", String.format(java.util.Locale.US, "%.1f×", o.danmakuSpeed), o.danmakuSpeed, .5f..2.5f) { change(o.copy(danmakuSpeed = it)) }
    ValueSlider("同时显示上限", "${o.danmakuDensity} 条", o.danmakuDensity.toFloat(), 4f..80f) { change(o.copy(danmakuDensity = it.toInt())) }
    // 描边粗细：0=无描边，原地生效不清在飞弹幕（DanmakuControlRules）。
    ValueSlider("描边粗细", if (o.danmakuStroke <= 0f) "无描边"
        else "${(o.danmakuStroke * 100).toInt()}%", o.danmakuStroke, 0f..2f) {
        change(o.copy(danmakuStroke = it)) }
    DanmakuSubhead("颜色")
    FunctionToggle("使用原弹幕颜色", o.useOriginalColors, { change(o.copy(useOriginalColors = it)) })
    if (!o.useOriginalColors) DanmakuColorPicker(o, change)
    DanmakuSubhead("类型与过滤")
    FunctionToggle("滚动弹幕", o.showScrolling, { change(o.copy(showScrolling = it)) })
    FunctionToggle("顶部固定弹幕", o.showTop, { change(o.copy(showTop = it)) })
    FunctionToggle("底部固定弹幕", o.showBottom, { change(o.copy(showBottom = it)) })
    FunctionToggle("过滤屏内重复文字", o.filterDuplicates, { change(o.copy(filterDuplicates = it)) })
    // 操作控件显隐不影响弹幕（恒保留），不再提供开关。
}

@Composable
private fun ValueSlider(title: String, label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    // 优化07：标签左、数值右舱、滑杆贴行，密度/速度/不透明/字号同排版。
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(label, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        }
        YzSlider(value, change, valueRange = range,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { contentDescription = "$title，当前 $label" })
    }
}

@Composable
private fun DanmakuSubhead(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}
