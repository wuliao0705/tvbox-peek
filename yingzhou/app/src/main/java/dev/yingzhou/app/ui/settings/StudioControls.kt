package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.appearance.yzGlassCard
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
    // 与全 App 玻璃卡同一配方（渐变+发丝描边），不再是实色 Surface。
    Box(modifier.fillMaxWidth()
        .yzGlassCard(), content = { content() })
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

/** 分段选择：全 App 同一 YzSegmented（玻璃轨道+选中胶囊），触摸目标不缩水。 */
@Composable
internal fun StudioSwitch(
    labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit,
) {
    dev.yingzhou.app.ui.YzSegmented(labels, selected, onSelect, modifier.fillMaxWidth())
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
