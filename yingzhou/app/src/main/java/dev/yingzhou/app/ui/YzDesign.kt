package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 全 App 设计令牌：间距走 4 的倍数，页边距 16，圆角三档。
 * 页面只用这里的数值，避免各写一套造成土味参差。
 */
object YzSpace {
    val page = 16.dp
    val sectionGap = 24.dp
    val cardGap = 12.dp
    val itemGap = 8.dp
    val tight = 4.dp
}

object YzRadius {
    val card = 14.dp
    val poster = 10.dp
    val chip = 999.dp
    val sheet = 20.dp
}

/** 区块标题：标题左、弱化副题/动作右，层级靠字重与留白，不靠色块。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YzSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = YzSpace.page),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (actionLabel.isNotBlank() && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clip(RoundedCornerShape(YzRadius.chip))
                    .clickable(onClick = onAction)
                    .minimumInteractiveComponentSize().padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
    }
}

/** 克制标签：静默底色小字，选中才上强调色，不用描边大胶囊堆叠。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YzChip(label: String, selected: Boolean, modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null, enabled: Boolean = true) {
    val c = MaterialTheme.colorScheme
    val ink = if (selected) c.onPrimaryContainer else c.onSurfaceVariant
    Box(
        modifier
            .then(if (onClick != null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .clip(RoundedCornerShape(YzRadius.chip))
            .background(
                if (selected) c.primaryContainer else c.surfaceVariant.copy(alpha = .82f))
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .then(if (onClick != null) Modifier.semantics { this.selected = selected } else Modifier)
            .heightIn(min = 32.dp)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (enabled) ink else ink.copy(alpha = .38f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 图标尺寸三档：行内 18 / 标准 22 / 页头与空态 26。触摸目标永远 ≥48，不随图标缩小。 */
object YzIcon {
    val inline = 18.dp
    val standard = 22.dp
    val header = 26.dp
    val touch = 48.dp
}

/**
 * 带标签快捷键（豆瓣/Archive 式宫格入口）：图标上、文字下，一眼知道去哪。
 * 取代无标签小图标横滑条——找不到入口、靠猜图标是土味与难用的主因。
 */
@Composable
fun YzQuickAction(
    icon: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    description: String = label,
    compact: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(YzRadius.card))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .heightIn(min = if (compact) 52.dp else 60.dp)
            .padding(vertical = if (compact) 6.dp else 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp),
    ) {
        Box(
            Modifier.size(if (compact) 34.dp else 40.dp).clip(CircleShape)
                .background(if (selected) c.primaryContainer else c.surfaceVariant.copy(alpha = .78f)),
            contentAlignment = Alignment.Center,
        ) {
            SvgIcon(icon, null, Modifier.size(if (compact) 19.dp else YzIcon.standard),
                tint = if (selected) c.onPrimaryContainer else c.onSurface)
        }
        Text(
            label,
            style = if (compact) MaterialTheme.typography.labelSmall
                else MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) c.onSurface else c.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 文字页签（下划线式）：一级视图切换用它，不用一排 FilterChip。
 * chip 只留给筛选条件；页签与筛选混排同形是层级混乱的来源。
 */
@Composable
fun YzTextTabs(
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState())
            .padding(horizontal = YzSpace.page),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = index == selected
            Box(
                Modifier.heightIn(min = YzIcon.touch)
                    .selectable(active, role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    Modifier.padding(vertical = 12.dp),
                    maxLines = 1,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    color = if (active) c.onSurface else c.onSurfaceVariant,
                )
                if (active) Box(
                    Modifier.align(Alignment.BottomCenter).width(22.dp).height(3.dp)
                        .clip(RoundedCornerShape(2.dp)).background(c.primary),
                )
            }
        }
    }
}

/** 评分：SVG 星 + 数字，替代各页手写的「★」字符（字形随字体漂移、大小不一）。 */
@Composable
fun YzRating(score: String, modifier: Modifier = Modifier, tint: Color? = null) {
    val color = tint ?: MaterialTheme.colorScheme.primary
    Row(
        modifier.semantics { contentDescription = "评分 $score" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        SvgIcon("favorite-filled", null, Modifier.size(14.dp), tint = color)
        Text(
            score,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
        )
    }
}

/** 统一图标钮：48 触摸目标 + 22 图标 + 无障碍描述必填，杜绝 32/36dp 小钮误触。 */
@Composable
fun YzIconButton(
    icon: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    tint: Color? = null,
) {
    val c = MaterialTheme.colorScheme
    val ink = tint ?: if (selected) c.primary else c.onSurfaceVariant
    Box(
        modifier.size(YzIcon.touch).clip(CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        SvgIcon(icon, null, Modifier.size(YzIcon.standard),
            tint = if (enabled) ink else ink.copy(alpha = .38f))
    }
}

/** 分组小标题：设置/列表页的层级锚点，弱化小字 + 留白，不加色块。 */
@Composable
fun YzGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = YzSpace.page, end = YzSpace.page, top = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
