package dev.yingzhou.app.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzSelectedEdgeBrush
import dev.yingzhou.app.ui.appearance.yzGlassCard

/**
 * 沉浸式分组卡：一组一面玻璃——纵向微渐变 + 发丝描边 + 大圆角，
 * 标题带主色小竖条建立层级；行高随字号生长，不写死高度。
 */
@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    // 分组尾随计数徽标（如条目数）：与标题同行右置，扫读先知规模。
    trailing: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.runtime.CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
    // 与全 App 玻璃卡同一配方（ZoneChrome.yzGlassCard），不再自绘渐变。
    Column(modifier.fillMaxWidth().yzGlassCard()) {
        if (title.isNotBlank() || description != null) Column(
            Modifier.padding(start = YzSpace.page, end = YzSpace.page, top = 18.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (title.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // 夜航锚点：与全 App 区块标题同源水痕斜切，不再自绘船头小块。
                YzWakeMark(height = 20.dp)
                Text(title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f).semantics { heading() })
                if (trailing.isNotBlank()) Box(
                    Modifier.clip(YzShape.prowBadge)
                        .background(MaterialTheme.colorScheme.primaryContainer
                            .copy(alpha = .72f))
                        .border(1.dp, yzSelectedEdgeBrush(
                            MaterialTheme.colorScheme.primary), YzShape.prowBadge)
                        .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(trailing, style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 15.dp))
            }
        }
        content()
        Spacer(Modifier.height(6.dp))
    }
    }
}

@Composable
internal fun SettingsDivider() {
    // 12 条：真画发丝线（原为 2dp 空 Spacer，分组内行与行无界）。
    // 内缩对齐文字列（页边距+图标托+间距），不贴卡边。
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.padding(start = YzSpace.page + 54.dp, end = YzSpace.page)
            .fillMaxWidth().height(1.dp)
            .background(Brush.horizontalGradient(listOf(
                c.primary.copy(alpha = .22f),
                c.outlineVariant.copy(alpha = YzAlpha.hairline),
                androidx.compose.ui.graphics.Color.Transparent))),
    )
}

@Composable
internal fun SettingsNavigationRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: String? = null,
    // 列表流右值（如内核 Exo / 日夜浅色 / 版本号）：非空时替代箭头座，
    // 与预览一版「右值/箭头」一致；为空仍显示箭头。
    trailingValue: String? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val c = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled,
        interactionSource = source, shape = YzShape.prowControl,
        color = if (pressed) c.primaryContainer.copy(alpha = .38f)
            else androidx.compose.ui.graphics.Color.Transparent,
        contentColor = c.onSurface,
        // 内缩 8dp 裁涟漪成船头形，文字列与分组标题左缘仍对齐（内边距补回）。
        modifier = Modifier.fillMaxWidth().yzPressScale(source, .985f)
            .padding(horizontal = 8.dp)
            .alpha(if (enabled) 1f else .55f)
            .semantics(mergeDescendants = true) {
                if (!enabled) stateDescription = "暂不可用"
            }) {
        Row(Modifier.heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
            .padding(start = YzSpace.page - 8.dp, end = 2.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsRowIcon(icon, active = pressed)
            SettingsRowText(title, subtitle, Modifier.weight(1f))
            if (trailingValue != null) Text(trailingValue,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = if (pressed) c.primary else c.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(end = 6.dp))
            else
            // chevron 船头座：按压时座面转主色容器、箭头右移，指向感随手势走。
            Box(Modifier.size(38.dp)
                .padding(start = if (pressed) 3.dp else 0.dp)
                .clip(YzShape.prowControl)
                .background(if (pressed) c.primaryContainer.copy(alpha = .85f)
                    else c.surfaceContainerHigh.copy(alpha = .55f))
                .border(1.dp, yzEdgeBrush(LocalThemeDark.current, c.primary,
                    c.outlineVariant), YzShape.prowControl),
                contentAlignment = Alignment.Center) {
                SvgIcon("chevron", null, Modifier.size(19.dp),
                    tint = if (pressed) c.primary else c.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun SettingsRowText(title: String, subtitle: String, modifier: Modifier = Modifier,
    emphasized: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: String? = null,
) {
    val source = remember { MutableInteractionSource() }
    val c = MaterialTheme.colorScheme
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    // 路F 动效统一：开启态底色与单选行同 180ms 过渡，不再瞬变。
    val rowBg by animateColorAsState(
        if (checked) c.primary.copy(alpha = .06f)
        else androidx.compose.ui.graphics.Color.Transparent,
        tween(SettingsVisualRules.SELECTION_ANIM_MS), label = "switchRowBg")
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        .yzPressScale(source, .985f)
        .clip(YzShape.prowControl)
        .background(rowBg)
        // 开启态只染描边不平涂（优化21 选中口径），状态靠开关本体+描边。
        .then(if (checked) Modifier.border(1.dp,
            yzSelectedEdgeBrush(c.primary), YzShape.prowControl) else Modifier)
        .toggleable(value = checked, interactionSource = source,
            indication = ripple(), role = Role.Switch,
            onValueChange = { tapHaptic(); onCheckedChange(it) })
        .semantics(mergeDescendants = true) { stateDescription = if (checked) "已开启" else "已关闭" }
        .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
        .padding(start = YzSpace.page - 8.dp, end = YzSpace.page - 8.dp).padding(vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingsRowIcon(icon, active = checked)
        SettingsRowText(title, subtitle, Modifier.weight(1f), emphasized = checked)
        dev.yingzhou.app.ui.YzSwitch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun SettingsChoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val c = MaterialTheme.colorScheme
    val tapHaptic = dev.yingzhou.app.ui.rememberYzTapHaptic()
    // 路F：选中底色与预设/内核卡同 180ms 过渡（此前瞬变，两处手感不一致）。
    val rowBg by animateColorAsState(
        if (selected) c.primary.copy(alpha = .10f)
        else androidx.compose.ui.graphics.Color.Transparent,
        tween(SettingsVisualRules.SELECTION_ANIM_MS), label = "choiceRowBg")
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)
        .yzPressScale(source, .985f)
        .clip(YzShape.prowControl)
        // 优化51：选中加浅主色底+2dp 描边+尾部「使用中」实心徽标，
        // 此前只染描边，用户判切换不清晰（解码/缓冲/响度/历史共用此行）。
        .background(rowBg)
        .then(if (selected) Modifier
            .border(2.dp, yzSelectedEdgeBrush(c.primary), YzShape.prowControl)
            else Modifier)
        .selectable(selected = selected, interactionSource = source,
            indication = ripple(), role = Role.RadioButton,
            onClick = { tapHaptic(); onClick() })
        .semantics(mergeDescendants = true) { stateDescription = if (selected) "已选中" else "未选中" }
        .heightIn(min = SettingsInnerPageRules.ROW_MIN_DP.dp)
        .padding(start = YzSpace.page - 8.dp, end = YzSpace.page - 8.dp).padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(20.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .border(1.5.dp,
                        if (selected) c.primary else c.outlineVariant,
                        androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Box(
                    Modifier.size(10.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(c.primary))
            }
        }
        SettingsRowText(title, subtitle, Modifier.weight(1f), emphasized = selected)
        if (selected) SettingsSelectedBadge()
    }
}

/** 玻璃图标托：36dp 中性微渐变圆角块托住图标，所有行文字同一列对齐。 */
@Composable
internal fun SettingsRowIcon(icon: String?, active: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(42.dp)
        .then(if (active) Modifier.shadow(YzElevation.selected, NightBowSmall,
            clip = false, ambientColor = c.primary.copy(alpha = YzAlpha.glow),
            spotColor = c.primary.copy(alpha = YzAlpha.glow)) else Modifier)
        .clip(NightBowSmall)
        .background(Brush.linearGradient(listOf(
            c.primaryContainer.copy(alpha = if (active) .95f else .55f),
            c.surfaceContainer.copy(alpha = if (active) .75f else .60f),
        )))
        .border(1.dp,
            if (active) yzSelectedEdgeBrush(c.primary)
            else yzEdgeBrush(LocalThemeDark.current, c.primary, c.outlineVariant),
            NightBowSmall),
        contentAlignment = Alignment.Center) {
        if (icon != null) SvgIcon(icon, null, Modifier.size(21.dp),
            tint = if (active) c.primary else c.onSurface)
    }
}

/**
 * 路F 统一结果消息行：插件中心/快捷导入共用（此前各写一行 primary 小字，
 * 与正文同级看不出是结果）。主色容器浅底 + 关闭键，层级高于说明文字。
 */
@Composable
internal fun SettingsMessageRow(message: String, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(YzShape.prowControl)
        .background(c.primaryContainer.copy(alpha = .45f))
        .border(1.dp, yzSelectedEdgeBrush(c.primary), YzShape.prowControl)
        .padding(start = YzSpace.page - 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, color = c.onPrimaryContainer)
        TextButton(onClick = onDismiss) { Text("关闭") }
    }
}
