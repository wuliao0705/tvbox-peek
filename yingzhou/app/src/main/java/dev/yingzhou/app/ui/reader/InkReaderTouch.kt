package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzSlider

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.InkAction
import dev.yingzhou.app.reader.InkReaderRules
import kotlin.math.roundToInt

@Composable
internal fun InkTouchSettings(zones: List<InkAction>, speed: Int, update: (List<InkAction>) -> Unit,
    setSpeed: (Int) -> Unit) {
    var selected by remember { mutableIntStateOf(4) }
    Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).navigationBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("触控区域", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = { update(InkReaderRules.defaultZones) },
                modifier = Modifier.heightIn(min = 48.dp)) { Text("恢复默认") }
        }
        Text("先选屏幕位置，再指定动作。至少保留一处菜单。", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        repeat(3) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { column ->
                    val i = row * 3 + column
                    Surface(selected = i == selected, onClick = { selected = i },
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                        shape = MaterialTheme.shapes.small, color = if (selected == i) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant) {
                        Text(readerChoiceLabel(zones[i].label, i == selected),
                            Modifier.padding(vertical = 14.dp), textAlign = TextAlign.Center,
                            color = if (i == selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        val onlyMenu = zones[selected] == InkAction.MENU && zones.count { it == InkAction.MENU } == 1
        InkAction.entries.chunked(4).forEach { actions ->
            Row(Modifier.fillMaxWidth()) {
                actions.forEach { action ->
                    TextButton(onClick = { update(zones.toMutableList().apply { set(selected, action) }) },
                        enabled = !onlyMenu || action == InkAction.MENU,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        contentPadding = PaddingValues(0.dp)) {
                        if (zones[selected] == action) {
                            Icon(dev.yingzhou.app.ui.appGlyph("check"), null, Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                        }
                        Text(action.label)
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        ReaderSectionHeader("自动滚屏速度", "$speed dp/秒 · 上下滚动模式生效",
            Modifier.padding(top = 14.dp))
        YzSlider(speed.toFloat(), { setSpeed(it.roundToInt()) }, valueRange = 12f..72f, steps = 14)
        Text("自动滚屏会切到上下滚动；轻点或返回即停，章末自动停止。", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(24.dp))
    }
}
