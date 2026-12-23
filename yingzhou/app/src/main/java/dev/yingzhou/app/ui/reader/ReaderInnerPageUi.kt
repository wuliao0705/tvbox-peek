package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzChip

/**
 * 阅读内页统一层（53路D）：只服务 ui/reader，不改共享 Yz*。
 * 约定：页头 titleLarge+副题、分组 titleSmall+说明、选中实心+✓、
 * 可点行/按钮 ≥48dp、横屏内容限宽、空状态标题+原因+下一步。
 */

/** 选中标签统一加 ✓，已带 ✓ 不重复；未选中原样。 */
internal fun readerChoiceLabel(label: String, selected: Boolean): String =
    if (!selected || label.startsWith("✓")) label else "✓ $label"

/** 书架列表模式：横屏/宽屏双列；大字体回单列保可读。封面网格仍自适应多列。 */
internal fun readerShelfListColumns(widthDp: Int, fontScale: Float): Int =
    if (widthDp >= 600 && fontScale < 1.3f) 2 else 1

/** 发现双列书卡：宽屏三列，窄屏/大字体保持用户选择（1 或 2）。 */
internal fun readerDiscoveryColumns(widthDp: Int, twoColumns: Boolean, fontScale: Float): Int = when {
    !twoColumns -> 1
    widthDp >= 900 && fontScale < 1.3f -> 3
    else -> 2
}

/** 详情/编辑等内页正文最大宽：横屏不拉满整行。 */
internal fun readerInnerMaxWidthDp(widthDp: Int): Int = widthDp.coerceAtMost(760)

/** 底部弹层/菜单面板最大宽：横屏居中限宽，不贴满。 */
internal fun readerPanelMaxWidthDp(widthDp: Int): Int = widthDp.coerceAtMost(640)

/** 正文最大宽口径（与 TextPagination 边距上限同源说明）：横屏 960、竖屏 670。 */
internal fun readerBodyMaxWidthDp(landscape: Boolean): Int = if (landscape) 960 else 670

internal fun readerIsLandscape(widthDp: Int, heightDp: Int): Boolean = widthDp > heightDp

/** 统一分组头：左竖条 + 标题 + 可选计数/说明 + 右侧动作。 */
@Composable
internal fun ReaderSectionHeader(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(width = 3.dp, height = 16.dp)
            .background(colors.primary, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

/** 统一弹层页头：标题+副题+关闭（48dp）。 */
@Composable
internal fun ReaderSheetHeader(
    title: String,
    subtitle: String = "",
    onClose: (() -> Unit)? = null,
    closeDescription: String = "关闭",
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClose != null) IconButton(onClick = onClose,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("close"), closeDescription)
        }
    }
}

/** 统一空状态：标题说清没有啥，detail 说原因/下一步，动作 ≥48dp。 */
@Composable
internal fun ReaderEmptyState(
    title: String,
    detail: String,
    modifier: Modifier = Modifier,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
        if (actionLabel.isNotBlank() && onAction != null) {
            TextButton(onClick = onAction,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(actionLabel) }
        }
    }
}

/** 选中实心（YzChip 选中底）+ ✓ 的统一选择胶囊。 */
@Composable
internal fun ReaderChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    YzChip(readerChoiceLabel(label, selected), selected = selected,
        onClick = onClick, modifier = modifier, enabled = enabled)
}

/**
 * 统一选择行：选中实心 primary + ✓ + onPrimary，未选中静默底；
 * 整行 ≥56dp 可点，语义 selected 同步读屏。
 */
@Composable
internal fun ReaderChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val content = if (selected) colors.onPrimary else colors.onSurface
    val sub = if (selected) colors.onPrimary.copy(alpha = .85f)
        else colors.onSurfaceVariant
    Surface(
        modifier = modifier.fillMaxWidth()
            .semantics { this.selected = selected }
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.primary
            else colors.surfaceContainerLow.copy(alpha = .55f),
        contentColor = content,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (selected) "✓" else "○",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = content)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = content, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle,
                    style = MaterialTheme.typography.bodySmall, color = sub,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            trailing?.invoke()
        }
    }
}

/** 横屏弹层内容居中限宽容器（竖屏等同全宽）。 */
@Composable
internal fun ReaderPanelBox(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), content = content)
    }
}
