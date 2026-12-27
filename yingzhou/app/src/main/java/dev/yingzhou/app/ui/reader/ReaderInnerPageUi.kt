package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzZoneChip
import dev.yingzhou.app.ui.YzZoneSectionTitle
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzLiquidGlassPanel

/**
 * 阅读内页统一层：只服务 ui/reader，视觉委托四专区统一骨架
 * （YzZoneSectionTitle/YzZoneChip/液态玻璃，哥哥 2026-12-26 四专区
 * +海阔统一液态玻璃自有风格），不再阅读一套竖条标题/实心选中面。
 * 约定：分组水痕标题+说明、选中玻璃金+✓、可点行/按钮 ≥48dp、
 * 横屏内容限宽、空状态玻璃卡托字（壁纸上也看清）。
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
    // 标题行走四专区统一区块标题（水痕锚点+引线）；说明是整句解释，
    // 不塞进标题行 note 被省略号截断，缩进对齐标题第二行完整显示。
    Row(modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            YzZoneSectionTitle(title)
            if (subtitle.isNotBlank()) Text(subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 22.dp, top = 1.dp))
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
    // 空状态托在液态玻璃卡上：壁纸透出区块、文字不直接压在壁纸上。
    Column(modifier.fillMaxWidth()
        .yzLiquidGlassPanel(MaterialTheme.colorScheme, RoundedCornerShape(16.dp))
        .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface)
        if (detail.isNotBlank()) Text(detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
        if (actionLabel.isNotBlank() && onAction != null) {
            dev.yingzhou.app.ui.YzPrimaryButton(actionLabel, onAction,
                Modifier.heightIn(min = 48.dp))
        }
    }
}

/** 四专区统一 chip：选中玻璃金+✓（YzZoneChip 自带勾，不再拼 ✓ 双勾）。 */
@Composable
internal fun ReaderChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    YzZoneChip(label, selected = selected,
        onClick = onClick, modifier = modifier, enabled = enabled)
}

/**
 * 统一选择行：选中玻璃金 + ✓ + onPrimary，未选中静默液态玻璃
 * （随区块清晰度透壁纸，不再实心 primary/半透灰面）；整行 ≥56dp
 * 可点，语义 selected 同步读屏。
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
    Box(
        modifier = modifier.fillMaxWidth()
            .semantics { this.selected = selected }
            .yzLiquidGlass(colors, RoundedCornerShape(12.dp), selected = selected)
            .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick),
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

