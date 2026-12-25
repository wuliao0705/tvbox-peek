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
import dev.yingzhou.app.ui.yzLiquidGlass
import dev.yingzhou.app.ui.yzLiquidEdgeBrush
import dev.yingzhou.app.ui.YzIconKind
import dev.yingzhou.app.ui.YzSourceIconTile

@Composable
internal fun RowScope.SourceSummary(
    name: String,
    subtitle: String,
    selected: Boolean,
    icon: ImageVector?,
    detail: String? = null,
    error: String? = null,
    kind: YzIconKind? = null,
    badge: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    if (icon != null || kind != null) {
        // 站源图标座：彩色液态玻璃块+类型角标，选中光晕+对勾徽标，
        // 不再灰色 </> 船头座（哥哥 2026-12-26 全 App 图标升级）。
        YzSourceIconTile(
            kind = kind ?: YzIconKind.SOURCE, badge = badge,
            size = 40.dp, active = selected,
        )
        Spacer(Modifier.width(12.dp))
    }
    Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = colors.onSurface, fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold
                else androidx.compose.ui.text.font.FontWeight.Medium)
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
            .yzLiquidGlass(colors, YzShape.prowControl, elevation = 1.dp)
            .clickable(enabled = enabled, role = Role.Button) { expanded = true }
            .semantics { contentDescription = "$name 更多操作" },
            contentAlignment = Alignment.Center) {
            dev.yingzhou.app.ui.YzGlassIconTile(kind = YzIconKind.MORE, size = 28.dp)
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false },
            modifier = Modifier.border(1.dp,
                yzLiquidEdgeBrush(colors), androidx.compose.foundation.shape.RoundedCornerShape(14.dp)),
            containerColor = colors.surfaceContainer.copy(alpha = .97f),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)) {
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
        leadingIcon = { dev.yingzhou.app.ui.YzGlassIconTile(glyph = null, seed = label, size = 26.dp, enabled = !destructive) }, onClick = onClick)
}
