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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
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
    // 大目录下分组只随目录/快速开关/筛选词重算，勾选变化不重遍历全表。
    val eligible = remember(sources, quick) {
        sources.filter { it.searchable && (!quick || it.quickSearch) }
    }
    val query = filter.trim()
    val groups = remember(eligible, query) {
        eligible.filter {
            query.isEmpty() || it.name.contains(query, true) || it.groupName.contains(query, true)
        }.groupBy { it.groupId }
    }
    // 已选里混有当前不可见项（开了快速开关被滤掉、或目录已失效）时必须显形：
    // 否则「完成 (N)」与眼前勾选对不上，用户也清不掉。
    val eligibleIds = remember(eligible) { eligible.mapTo(HashSet()) { it.id } }
    val hiddenSelected = remember(selected, eligibleIds) { selected.count { it !in eligibleIds } }
    val visibleSelected = selected.size - hiddenSelected

    Column(modifier.fillMaxWidth().background(mediaReadingColor())) {
        MediaQuery(filter, { filter = it.take(200) }, "筛选接口或来源")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "可搜 ${eligible.size} 个 · 已选 $visibleSelected 个" +
                    if (quick) "（仅快速源）" else "",
                Modifier.padding(end = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            TextButton(
                onClick = { onChange(selected + eligibleIds) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("全选") }
            TextButton(
                onClick = { onChange(emptySet()) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("清空") }
            TextButton(
                onClick = { onChange(eligible.firstOrNull()?.let { setOf(it.id) } ?: emptySet()) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("首个来源") }
        }
        if (hiddenSelected > 0) Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "另有 $hiddenSelected 个已选不在当前列表（快速筛选或已失效）",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            TextButton(
                onClick = { onChange(selected intersect eligibleIds) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("清除这些") }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            groups.forEach { (groupId, entries) ->
                item(key = "interface:$groupId") {
                    val ids = entries.map { it.id }.toSet()
                    val checkedCount = entries.count { it.id in selected }
                    val state = when {
                        checkedCount == 0 -> ToggleableState.Off
                        checkedCount == entries.size -> ToggleableState.On
                        else -> ToggleableState.Indeterminate
                    }
                    MediaDivider()
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .semantics {
                            contentDescription =
                                "${entries.first().groupName}，共 ${entries.size} 个来源，已选 $checkedCount 个"
                        }
                        .toggleable(state == ToggleableState.On, role = Role.Checkbox,
                            onValueChange = { value ->
                                onChange(if (value) selected + ids else selected - ids)
                            }), verticalAlignment = Alignment.CenterVertically) {
                        TriStateCheckbox(state, null, Modifier.padding(end = 12.dp))
                        Text("${entries.first().groupName} (${entries.size})",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (checkedCount > 0) Text(
                            "已选 $checkedCount",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                items(entries, key = { it.id }) { source ->
                    val checked = source.id in selected
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp)
                        .toggleable(checked, role = Role.Checkbox, onValueChange = { value ->
                            onChange(if (value) selected + source.id else selected - source.id)
                        }), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null, Modifier.padding(end = 12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(source.name, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (!source.quickSearch) Text(
                                "非快速源",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(
                            onClick = { onChange(setOf(source.id)) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("单选") }
                    }
                }
            }
            if (groups.isEmpty()) item(key = "picker-empty") {
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Text(
                        if (eligible.isEmpty()) {
                            if (quick) "没有支持快速搜索的来源，可关掉「仅快速源」再选。"
                            else "没有可搜索的来源，请刷新来源后重试。"
                        } else "没有匹配「$query」的来源",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (eligible.isNotEmpty() && query.isNotEmpty()) TextButton(
                        onClick = { filter = "" },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("清空筛选") }
                }
            }
        }
        TextButton(
            onClick = onDone,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .navigationBarsPadding(),
        ) {
            Text("完成（已选 ${selected.size} 个）")
        }
    }
}
