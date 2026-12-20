package dev.yingzhou.app.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback

/**
 * 表单控件共享件（审计结论：漂移主因是 YzDesign 缺组件，页面只能裸用 M3）。
 * 学 AVBox/CatTV 同栈 M3 全新设计 + OneFilm「设置页与播放弹窗共用一套参数控件」：
 * 开关/滑杆全 App 一套面色与触感，页面不再各配 colors。
 * 开关切换给轻触感确认（已生效信号），onCheckedChange=null 的只读开关
 * （整行可点场景）不震、不抢行点击。
 */
@Composable
fun YzSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange?.let { change ->
            { value: Boolean ->
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                change(value)
            }
        },
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onPrimary,
            checkedTrackColor = c.primary,
            checkedBorderColor = c.primary,
            uncheckedThumbColor = c.onSurfaceVariant,
            uncheckedTrackColor = c.surfaceContainerHigh,
            uncheckedBorderColor = c.outlineVariant,
            disabledCheckedThumbColor = c.onPrimary.copy(alpha = YzAlpha.disabled),
            disabledCheckedTrackColor = c.primary.copy(alpha = YzAlpha.disabled),
            disabledUncheckedThumbColor =
                c.onSurfaceVariant.copy(alpha = YzAlpha.disabled),
            disabledUncheckedTrackColor =
                c.surfaceContainerHigh.copy(alpha = YzAlpha.disabled),
        ),
    )
}

/**
 * 滑杆共享件：主色已走轨道 + 玻璃面未走轨道 + 主色拇指，
 * 与进度条/字幕/亮度等各页滑杆同语言；拖动结束触感确认落点。
 * 播放进度条（PlayerVideoControls）有自有交互源与大拇指，不走此件。
 */
@Composable
fun YzSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onValueChangeFinished: (() -> Unit)? = null,
    steps: Int = 0,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        onValueChangeFinished = {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onValueChangeFinished?.invoke()
        },
        colors = SliderDefaults.colors(
            thumbColor = c.primary,
            activeTrackColor = c.primary,
            inactiveTrackColor = c.surfaceContainerHigh,
            activeTickColor = c.onPrimary.copy(alpha = .55f),
            inactiveTickColor = c.onSurfaceVariant.copy(alpha = .45f),
            disabledThumbColor = c.primary.copy(alpha = YzAlpha.disabled),
            disabledActiveTrackColor = c.primary.copy(alpha = YzAlpha.disabled),
            disabledInactiveTrackColor =
                c.surfaceContainerHigh.copy(alpha = YzAlpha.disabled),
        ),
        interactionSource = interaction,
        steps = steps,
        valueRange = valueRange,
    )
}
