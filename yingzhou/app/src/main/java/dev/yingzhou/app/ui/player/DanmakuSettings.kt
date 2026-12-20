package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.yingzhou.app.player.PlaybackDisplayOptions

@Composable
internal fun DanmakuSettings(o: PlaybackDisplayOptions, change: (PlaybackDisplayOptions) -> Unit, shortDrama: Boolean = false) {
    FunctionToggle("显示弹幕", o.showDanmaku, { change(o.copy(showDanmaku = it)) })
    if (!shortDrama) Text("弹幕是滚动评论，与视频字幕轨道分开控制。", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    ValueSlider("显示高度", "${(o.danmakuArea * 100).toInt()}%", o.danmakuArea, .15f..1f) { change(o.copy(danmakuArea = it)) }
    ValueSlider("文字大小", "${o.danmakuTextSp.toInt()} sp", o.danmakuTextSp, 10f..36f) { change(o.copy(danmakuTextSp = it)) }
    ValueSlider("透明度", "${(o.danmakuOpacity * 100).toInt()}%", o.danmakuOpacity, .1f..1f) { change(o.copy(danmakuOpacity = it)) }
    ValueSlider("移动速度", String.format(java.util.Locale.US, "%.1f×", o.danmakuSpeed), o.danmakuSpeed, .5f..2.5f) { change(o.copy(danmakuSpeed = it)) }
    ValueSlider("同时显示上限", "${o.danmakuDensity} 条", o.danmakuDensity.toFloat(), 4f..80f) { change(o.copy(danmakuDensity = it.toInt())) }
    FunctionToggle("使用原弹幕颜色", o.useOriginalColors, { change(o.copy(useOriginalColors = it)) })
    if (!o.useOriginalColors) DanmakuColorPicker(o, change)
    FunctionToggle("滚动弹幕", o.showScrolling, { change(o.copy(showScrolling = it)) })
    FunctionToggle("顶部固定弹幕", o.showTop, { change(o.copy(showTop = it)) })
    FunctionToggle("底部固定弹幕", o.showBottom, { change(o.copy(showBottom = it)) })
    FunctionToggle("过滤屏内重复文字", o.filterDuplicates, { change(o.copy(filterDuplicates = it)) })
    FunctionToggle("操作控件显示时保留弹幕", o.danmakuBehindControls, { change(o.copy(danmakuBehindControls = it)) })
}

@Composable
private fun ValueSlider(title: String, label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        }
        YzSlider(value, change, valueRange = range, modifier = Modifier.fillMaxWidth())
    }
}
