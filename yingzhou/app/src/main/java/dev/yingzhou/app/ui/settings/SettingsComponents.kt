package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.YzRadius
import dev.yingzhou.app.ui.YzSpace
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
                // 夜航锚点：船头形小块替代竖条，标题升一档大字。
                Spacer(Modifier.width(14.dp).height(22.dp)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 3.dp,
                        bottomEnd = 12.dp, bottomStart = 3.dp))
                    .background(Brush.linearGradient(listOf(
                        MaterialTheme.colorScheme.primary,
                        androidx.compose.ui.graphics.lerp(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary, .65f)))))
                Text(title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() })
            }
            description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 24.dp))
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
    HorizontalDivider(
        modifier = Modifier.padding(start = YzSpace.page + 54.dp, end = YzSpace.page),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.hairline),
    )
}

@Composable
internal fun SettingsNavigationRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: String? = null,
) {
    Surface(onClick = onClick, enabled = enabled, color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            if (!enabled) stateDescription = "暂不可用"
        }) {
        Row(Modifier.heightIn(min = 70.dp).padding(start = YzSpace.page, end = 10.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SettingsRowIcon(icon)
            SettingsRowText(title, subtitle, Modifier.weight(1f))
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f)),
                contentAlignment = Alignment.Center) {
                SvgIcon("chevron", null, Modifier.size(19.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun SettingsRowText(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface)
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
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch,
        onValueChange = onCheckedChange)
        .semantics(mergeDescendants = true) { stateDescription = if (checked) "已开启" else "已关闭" }
        .heightIn(min = 70.dp).padding(horizontal = YzSpace.page, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        SettingsRowIcon(icon)
        SettingsRowText(title, subtitle, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
internal fun SettingsChoiceRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .semantics(mergeDescendants = true) { stateDescription = if (selected) "已选中" else "未选中" }
        .heightIn(min = 70.dp).padding(horizontal = YzSpace.page, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            RadioButton(selected = selected, onClick = null)
        }
        SettingsRowText(title, subtitle, Modifier.weight(1f))
    }
}

/** 玻璃图标托：36dp 中性微渐变圆角块托住图标，所有行文字同一列对齐。 */
@Composable
internal fun SettingsRowIcon(icon: String?) {
    Box(Modifier.size(42.dp).clip(NightBowSmall)
        .background(Brush.linearGradient(listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f),
            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .60f),
        )))
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f),
            NightBowSmall),
        contentAlignment = Alignment.Center) {
        if (icon != null) SvgIcon(icon, null, Modifier.size(21.dp),
            tint = MaterialTheme.colorScheme.onSurface)
    }
}
