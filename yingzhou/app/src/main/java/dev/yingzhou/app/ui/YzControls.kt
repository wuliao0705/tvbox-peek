package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
 * 单选行（优化21，优化53 统一）：弹窗/面板内互斥选项的唯一行形——
 * 选中主色描边 + 圆点 + 「✓ 使用中」徽标、面保持静默玻璃，不平涂主色；
 * 未选中发丝描边。取代裸 RadioButton + 纯文字行（选中态靠小圆圈、
 * 整行无面，扫读找不到当前项）。触觉与开关/滑杆同档，行高 ≥56。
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
            .heightIn(min = YzInnerRules.rowMinHeightDp(subtitle.isNotBlank()).dp)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.option) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledRow)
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
                color = c.onSurfaceVariant, maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        // 选中徽标与设置行同信号（优化53）：只靠描边/圆点扫读不够。
        if (selected) YzSelectedBadge()
    }
}

/** 行首图标座（设置行/开关行共用）：40dp 船头座，选中/开启转主色容器面。 */
@Composable
private fun YzRowIconSeat(icon: String, active: Boolean) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(YzInnerSpec.rowIconSeat)
            .clip(YzShape.prowControl)
            .background(
                if (active) c.primaryContainer.copy(alpha = .85f)
                else yzQuietBrush(c.surfaceContainerHigh, c.surfaceContainer),
            )
            .border(
                1.dp,
                if (active) yzSelectedEdgeBrush(c.primary)
                else yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
                YzShape.prowControl,
            ),
        contentAlignment = Alignment.Center,
    ) {
        SvgIcon(
            icon, null, Modifier.size(YzIcon.standard),
            tint = if (active) c.onPrimaryContainer else c.onSurfaceVariant,
        )
    }
}

/** 行文字列（标题/副题）：标题单行截断、副题最多两行，字号走主题排版。 */
@Composable
private fun YzRowTexts(
    title: String,
    subtitle: String,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
            color = c.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = c.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 设置行（内页统一行形，优化53 路F）：标题/副题/右值/选中徽标一套口径。
 * - 行高 ≥56（带副题 ≥64，YzInnerRules.rowMinHeightDp），放在分组玻璃卡内，
 *   横向内边距与卡内边距同值，文字列与分组标题左缘对齐；
 * - selected=true：主色淡面 + 2dp 选中描边 + 「✓ 使用中」徽标（右值仍显示
 *   在徽标左侧）；selectable=true 时按单选语义播报（互斥选项组用），
 *   否则按普通按钮语义（导航/动作行用，showChevron 给箭头）；
 * - value 只传真实当前值（如内核名/版本号/已选档位），无真值留空不编造；
 * - trailing 自定义槽优先级最高（放开关/滑杆等控件时用，见 yzRowTrailing），
 *   传了 trailing 就不再画徽标/右值/箭头，避免右端挤两套信号；
 * - onClick=null 为只读信息行（不震、不抢点击）。
 */
@Composable
fun YzSettingRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    value: String = "",
    selected: Boolean = false,
    selectable: Boolean = false,
    enabled: Boolean = true,
    icon: String? = null,
    showChevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val shape = YzShape.prowControl
    val trailingKind = yzRowTrailing(
        selected = selected,
        hasValue = value.isNotBlank(),
        hasCustomTrailing = trailing != null,
        showChevron = showChevron,
    )
    Row(
        modifier.fillMaxWidth()
            .heightIn(min = YzInnerRules.rowMinHeightDp(subtitle.isNotBlank()).dp)
            .then(if (onClick != null && enabled) Modifier.yzPressScale(source, YzPressTier.row) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledRow)
            .clip(shape)
            .then(
                if (selected) Modifier.background(c.primary.copy(alpha = .10f))
                    .border(2.dp, yzSelectedEdgeBrush(c.primary), shape)
                else Modifier,
            )
            .then(
                when {
                    onClick == null -> Modifier
                    selectable -> Modifier.selectable(
                        selected = selected,
                        interactionSource = source,
                        indication = null,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        },
                    )
                    else -> Modifier.clickable(
                        interactionSource = source,
                        indication = null,
                        enabled = enabled,
                        role = Role.Button,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onClick()
                        },
                    )
                },
            )
            .then(
                if (selectable) Modifier.semantics {
                    this.selected = selected
                    stateDescription = if (selected) "已选中" else "未选中"
                } else Modifier,
            )
            .padding(horizontal = YzInnerSpec.rowPaddingH, vertical = YzInnerSpec.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
    ) {
        if (icon != null) YzRowIconSeat(icon, active = selected)
        YzRowTexts(title, subtitle, emphasized = selected, modifier = Modifier.weight(1f))
        when (trailingKind) {
            YzRowTrailing.Custom -> trailing?.invoke()
            YzRowTrailing.Badge -> {
                if (value.isNotBlank()) Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 120.dp),
                )
                YzSelectedBadge()
            }
            YzRowTrailing.ValueChevron, YzRowTrailing.Value -> {
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 160.dp),
                )
                if (trailingKind == YzRowTrailing.ValueChevron) SvgIcon(
                    "chevron", null, Modifier.size(YzIcon.inline),
                    tint = c.onSurfaceVariant,
                )
            }
            YzRowTrailing.Chevron -> SvgIcon(
                "chevron", null, Modifier.size(YzIcon.inline),
                tint = c.onSurfaceVariant,
            )
            YzRowTrailing.None -> Unit
        }
    }
}

/**
 * 开关行（内页统一行形，优化53 路F）：整行可点切换（Role.Switch 语义 +
 * 已开启/已关闭播报），开关本体只读不抢点击；开启态只染选中描边不平涂，
 * 状态靠开关本体 + 描边双信号。行高口径同 YzSettingRow（≥56/64）。
 */
@Composable
fun YzSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    enabled: Boolean = true,
    icon: String? = null,
) {
    val c = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val shape = YzShape.prowControl
    Row(
        modifier.fillMaxWidth()
            .heightIn(min = YzInnerRules.rowMinHeightDp(subtitle.isNotBlank()).dp)
            .then(if (enabled) Modifier.yzPressScale(source, YzPressTier.row) else Modifier)
            .alpha(if (enabled) 1f else YzAlpha.disabledRow)
            .clip(shape)
            .then(
                if (checked) Modifier.border(1.dp, yzSelectedEdgeBrush(c.primary), shape)
                else Modifier,
            )
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = { value ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onCheckedChange(value)
                },
            )
            .semantics(mergeDescendants = true) {
                stateDescription = if (checked) "已开启" else "已关闭"
            }
            .padding(horizontal = YzInnerSpec.rowPaddingH, vertical = YzInnerSpec.rowPaddingV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
    ) {
        if (icon != null) YzRowIconSeat(icon, active = checked)
        YzRowTexts(title, subtitle, emphasized = checked, modifier = Modifier.weight(1f))
        YzSwitch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
