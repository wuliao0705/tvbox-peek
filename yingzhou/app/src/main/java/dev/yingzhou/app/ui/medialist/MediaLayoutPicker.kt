package dev.yingzhou.app.ui.medialist

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Compact, explicit 1/2/3-per-row selector. Each option keeps a 48dp touch target. */
@Composable
internal fun MediaLayoutPicker(
    layout: MediaListLayout,
    onLayoutChange: (MediaListLayout) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MediaListLayout.entries.forEach { option ->
            val selected = layout == option
            Box(Modifier.size(48.dp)
                .selectable(selected, role = Role.RadioButton, onClick = { onLayoutChange(option) })
                .semantics { contentDescription = "每行${option.columns}项" }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(38.dp)
                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                        RoundedCornerShape(4.dp)), contentAlignment = Alignment.Center) {
                    Text(option.columns.toString(), style = MaterialTheme.typography.labelLarge,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
