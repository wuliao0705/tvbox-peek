package dev.yingzhou.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun StudioPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
        color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(dense = true, surface = colors.surface),
        contentColor = colors.onSurface,
        content = content)
}

@Composable
internal fun StudioGroup(
    icon: ImageVector, title: String, summary: String, open: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(open) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .heightIn(min = 56.dp).padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    color = colors.onSurface)
                if (!expanded) StudioNote(summary)
            }
            Icon(if (expanded) dev.yingzhou.app.ui.appGlyph("collapse") else dev.yingzhou.app.ui.appGlyph("expand"),
                null, tint = colors.onSurfaceVariant)
        }
        AnimatedVisibility(visible = expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 36.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .35f))
    }
}

@Composable
internal fun StudioNote(value: String) {
    Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A single recessed track instead of separate chips. Keep full-size hit areas. */
@Composable
internal fun StudioSwitch(
    labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant.copy(alpha = .38f))
        .padding(4.dp).selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, label ->
            val checked = selected == index
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                .selectable(checked, role = Role.RadioButton, onClick = { onSelect(index) })
                .semantics { stateDescription = if (checked) "已选中" else "未选中" }
                .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center) {
                Box(Modifier.matchParentSize().background(if (checked) colors.surface else Color.Transparent,
                    RoundedCornerShape(8.dp)))
                Text(label, Modifier.padding(horizontal = 4.dp, vertical = 7.dp), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (checked) colors.onSurface else colors.onSurfaceVariant,
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun StudioSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String,
    finish: () -> Unit, change: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(display, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium)
        }
        Slider(value, onValueChange = change, valueRange = range, onValueChangeFinished = finish,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label; stateDescription = display })
    }
}
