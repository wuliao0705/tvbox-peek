package dev.yingzhou.app.ui.selection

import androidx.compose.ui.graphics.RectangleShape
import dev.yingzhou.app.ui.medialist.MediaQuery
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.PlayGroup

/** The main bar stays compact even for hundreds of long-named lines or volumes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectionSourceRow(groups: List<PlayGroup>, selected: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, unit: String = "集", heading: String = "当前线路 / 卷册") {
    var open by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val active = groups.getOrNull(selected)
    Surface(onClick = { query = ""; open = true }, enabled = groups.isNotEmpty(),
        modifier = modifier.heightIn(min = 48.dp), color = Color.Transparent) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("$heading · ${active?.episodes?.size ?: 0} $unit", style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant)
                Text(active?.name?.ifBlank { "线路 / 卷册 ${selected + 1}" } ?: "暂无目录",
                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(dev.yingzhou.app.ui.appGlyph("unfold"), "选择线路或卷册", Modifier.padding(start = 8.dp).size(22.dp), tint = colors.primary)
        }
    }
    if (open) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { open = false }, sheetState = sheet,
            containerColor = colors.surface) {
            BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(.88f).imePadding().padding(horizontal = 16.dp)) {
                val toolsLimit = maxHeight * .55f
                val matches = remember(groups, query) {
                    val term = query.trim()
                    groups.indices.filter { term.isEmpty() || groups[it].name.contains(term, true) || term.toIntOrNull() == it + 1 }
                }
                Column(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().heightIn(max = toolsLimit).verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("线路与卷册 · ${groups.size}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    SelectionIcon(dev.yingzhou.app.ui.appGlyph("close"), "关闭线路与卷册", { open = false })
                }
                MediaQuery(query, { query = it.take(120) }, "搜索完整名称或线路序号")
                if (matches.isEmpty()) Text("没有匹配的线路或卷册", Modifier.padding(20.dp), color = colors.onSurfaceVariant)
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(matches, key = { it }) { index ->
                        val group = groups[index]
                        Surface(onClick = { onSelect(index); open = false }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                            color = if (index == selected) colors.primaryContainer else Color.Transparent,
                            contentColor = if (index == selected) colors.onPrimaryContainer else colors.onSurface,
                            shape = RectangleShape) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(group.name.ifBlank { "线路 / 卷册 ${index + 1}" }, style = MaterialTheme.typography.bodyLarge)
                                    Text("${index + 1} · ${group.episodes.size} $unit", Modifier.padding(top = 4.dp),
                                        style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                                }
                                if (index == selected) Icon(dev.yingzhou.app.ui.appGlyph("check"), "当前选择", Modifier.padding(start = 8.dp).size(22.dp), tint = colors.primary)
                            }
                        }
                    }
                }
                }
            }
        }
    }
}
