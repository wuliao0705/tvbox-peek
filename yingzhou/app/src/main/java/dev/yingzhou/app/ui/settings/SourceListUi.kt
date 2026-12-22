package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedEdgeBrush

@Composable
internal fun RowScope.SourceSummary(
    name: String,
    subtitle: String,
    selected: Boolean,
    icon: ImageVector?,
    detail: String? = null,
    error: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    if (icon != null) {
        // 图标进船头玻璃座：选中主色容器面+对勾，未选中静默玻璃（优化11）。
        Box(Modifier.size(40.dp).clip(YzShape.prowControl)
            .background(
                if (selected) Brush.linearGradient(listOf(
                    colors.primaryContainer.copy(alpha = .92f),
                    colors.primaryContainer.copy(alpha = .55f)))
                else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(1.dp,
                if (selected) yzSelectedEdgeBrush(colors.primary)
                else yzEdgeBrush(LocalThemeDark.current, colors.primary, colors.outlineVariant),
                YzShape.prowControl),
            contentAlignment = Alignment.Center) {
            Icon(if (selected) dev.yingzhou.app.ui.appGlyph("check") else icon,
                if (selected) "当前使用" else null, Modifier.size(20.dp),
                tint = if (selected) colors.primary else colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
    }
    Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = colors.onSurface, fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Medium
                else androidx.compose.ui.text.font.FontWeight.Normal)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!error.isNullOrBlank()) Text(error, color = colors.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun SourceOverflow(
    name: String,
    enabled: Boolean,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) expanded = false }
    val colors = MaterialTheme.colorScheme
    Box {
        // 更多操作收敛为小玻璃钮（44dp 触控），不再大方块座抢行宽（优化11）。
        Box(Modifier.size(44.dp).alpha(if (enabled) 1f else YzAlpha.disabled)
            .clip(YzShape.prowControl)
            .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(1.dp, yzEdgeBrush(LocalThemeDark.current, colors.primary,
                colors.outlineVariant), YzShape.prowControl)
            .clickable(enabled = enabled, role = Role.Button) { expanded = true }
            .semantics { contentDescription = "$name 更多操作" },
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("more"), null, Modifier.size(20.dp),
                tint = colors.onSurfaceVariant)
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            content { expanded = false }
        }
    }
}

@Composable
internal fun SourceMenuAction(
    label: String,
    image: ImageVector,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    DropdownMenuItem(text = { Text(label, color = color, style = MaterialTheme.typography.bodyLarge) },
        leadingIcon = { Icon(image, null, Modifier.size(22.dp), tint = color) }, onClick = onClick)
}
