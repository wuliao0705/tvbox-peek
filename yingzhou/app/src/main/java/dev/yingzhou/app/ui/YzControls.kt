package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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

/**
 * 单选行（优化21）：弹窗/面板内互斥选项的唯一行形——选中只染描边 +
 * 圆点、面保持静默玻璃，不平涂主色；未选中发丝描边。取代裸 RadioButton
 * + 纯文字行（选中态靠小圆圈、整行无面，扫读找不到当前项）。
 * 触觉与开关/滑杆同档，行高 ≥52 拇指可达。
 */
@androidx.compose.runtime.Composable
fun YzOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    enabled: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val shape = YzShape.prowControl
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .then(if (enabled) Modifier.yzPressScale(source, .98f) else Modifier)
            .alpha(if (enabled) 1f else .55f)
            .clip(shape)
            .background(yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer))
            .border(
                if (selected) 1.5.dp else 1.dp,
                if (selected) yzSelectedEdgeBrush(c.primary)
                else yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
                shape,
            )
            .clickable(
                interactionSource = source, indication = null, enabled = enabled,
                role = androidx.compose.ui.semantics.Role.RadioButton,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            )
            .semantics { this.selected = selected }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement
            .spacedBy(YzSpace.rowGap),
    ) {
        // 圆点座：选中实心主色点 + 主色环，未选中空环。
        androidx.compose.foundation.layout.Box(
            Modifier.size(20.dp).clip(androidx.compose.foundation.shape.CircleShape)
                .border(
                    1.5.dp,
                    if (selected) c.primary else c.outlineVariant,
                    androidx.compose.foundation.shape.CircleShape,
                ),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            if (selected) androidx.compose.foundation.layout.Box(
                Modifier.size(10.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(c.primary),
            )
        }
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            androidx.compose.material3.Text(
                label, style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                    else androidx.compose.ui.text.font.FontWeight.Normal,
                color = if (selected) c.onSurface else c.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) androidx.compose.material3.Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
    }
}
