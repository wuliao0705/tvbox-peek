package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.medialist.MediaAction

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
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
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
            maxLines = 1, overflow = TextOverflow.Ellipsis)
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
    Box {
        MediaAction(dev.yingzhou.app.ui.appGlyph("more"), "$name 更多操作", enabled) { expanded = true }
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
