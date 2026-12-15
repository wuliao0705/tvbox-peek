package dev.yingzhou.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.player.SearchSource

/** Bounded source picker: inline below playback, or hosted by the standalone form. */
@Composable
internal fun SearchSourcePicker(
    sources: List<SearchSource>, selected: Set<String>, quick: Boolean,
    onChange: (Set<String>) -> Unit, onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var filter by rememberSaveable { mutableStateOf("") }
    val eligible = sources.filter { it.searchable && (!quick || it.quickSearch) }
    val groups = eligible.filter {
        filter.isBlank() || it.name.contains(filter, true) || it.groupName.contains(filter, true)
    }.groupBy { it.groupId }
    Column(modifier.fillMaxWidth().background(mediaReadingColor())) {
        MediaQuery(filter, { filter = it.take(200) }, "筛选接口或来源")
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { onChange(eligible.map { it.id }.toSet()) }) { Text("全选") }
            TextButton(onClick = { onChange(emptySet()) }) { Text("清空") }
            TextButton(onClick = { onChange(eligible.firstOrNull()?.let { setOf(it.id) } ?: emptySet()) }) { Text("首个来源") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            groups.forEach { (groupId, entries) ->
                item(key = "interface:$groupId") {
                    val ids = entries.map { it.id }.toSet()
                    val checked = selected.containsAll(ids)
                    MediaDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(checked, role = Role.Checkbox, onValueChange = { value ->
                            onChange(if (value) selected + ids else selected - ids)
                        }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null, Modifier.padding(end = 12.dp))
                        Text("${entries.first().groupName} (${entries.size})", style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                items(entries, key = { it.id }) { source ->
                    val checked = source.id in selected
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp)
                        .toggleable(checked, role = Role.Checkbox, onValueChange = { value ->
                            onChange(if (value) selected + source.id else selected - source.id)
                        }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null, Modifier.padding(end = 12.dp))
                        Text(source.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { onChange(setOf(source.id)) }) { Text("单选") }
                    }
                }
            }
            if (groups.isEmpty()) item {
                Text(if (eligible.isEmpty()) "没有可搜索的来源，请调整快速搜索或刷新来源。" else "没有匹配的来源",
                    Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("完成 (${selected.size})")
        }
    }
}
