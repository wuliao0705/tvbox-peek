package dev.yingzhou.app.ui.recommend

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.search.SearchSourcePicker

/**
 * 推荐找源范围条：五档范围横滑选择 + 摘要 + 「选择」入口（单选/勾选时出现）。
 * 范围与勾选由 ViewModel 持有并持久化，这里只渲染与回调。
 */
@Composable
internal fun RecommendSourceScopeBar(state: RecommendState, vm: RecommendViewModel) {
    var picker by rememberSaveable { mutableStateOf(false) }
    // 摘要随目录/勾选缓存：找源进度每 300ms 发布一次状态，旧版每次重组全目录过滤统计。
    val summary = remember(state.sourceScope, state.catalog, state.currentGroupId,
        state.currentSourceId, state.selectedGroupIds, state.selectedSourceIds,
        state.singleSourceId, state.quickOnly) {
        if (state.catalog.isEmpty()) "" else recommendScopeSummary(state.sourceScope, state.catalog,
            state.currentGroupId, state.currentSourceId, state.selectedGroupIds,
            state.selectedSourceIds, state.singleSourceId, state.quickOnly)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("找播放源范围", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RecommendSourceScope.entries.forEach { scope ->
                YzChip(scope.label, selected = state.sourceScope == scope,
                    onClick = { vm.setSourceScope(scope) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    state.catalogLoading && state.catalog.isEmpty() -> "正在读取接口目录…"
                    state.catalog.isEmpty() -> state.sourceScope.hint
                    else -> summary
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (state.sourceScope in setOf(RecommendSourceScope.SINGLE_SOURCE,
                    RecommendSourceScope.SELECTED_INTERFACES, RecommendSourceScope.SELECTED_SOURCES)) {
                TextButton(onClick = { vm.loadCatalog(); picker = true }) { Text("选择") }
            }
        }
        Row(Modifier.heightIn(min = 48.dp)
            .toggleable(state.quickOnly, role = Role.Checkbox, onValueChange = { vm.setQuickOnly(it) }),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(state.quickOnly, null, Modifier.padding(end = 8.dp))
            Text("仅快速搜索站源（更快）", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (picker) RecommendSourcePickerSheet(state, vm) { picker = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecommendSourcePickerSheet(state: RecommendState, vm: RecommendViewModel, onDone: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDone) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp)
            .navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(state.sourceScope.label, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            when {
                state.catalogLoading && state.catalog.isEmpty() ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在读取接口目录…", style = MaterialTheme.typography.bodyMedium)
                    }
                state.catalog.isEmpty() -> Text("没有可搜索的接口，请先在接口管理里添加或启用接口。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.sourceScope == RecommendSourceScope.SELECTED_SOURCES ->
                    SearchSourcePicker(
                        recommendEligibleSources(state.catalog, state.quickOnly),
                        state.selectedSourceIds, state.quickOnly,
                        onChange = { vm.setSelectedSources(it) }, onDone = onDone,
                        modifier = Modifier.weight(1f, fill = false))
                state.sourceScope == RecommendSourceScope.SELECTED_INTERFACES ->
                    InterfacePicker(state, vm, Modifier.weight(1f, fill = false))
                else -> SingleSourcePicker(state, vm, Modifier.weight(1f, fill = false))
            }
            if (state.sourceScope != RecommendSourceScope.SELECTED_SOURCES)
                TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("完成")
                }
        }
    }
}

@Composable
private fun InterfacePicker(state: RecommendState, vm: RecommendViewModel, modifier: Modifier = Modifier) {
    var filter by rememberSaveable { mutableStateOf("") }
    // 目录派生随输入缓存：打字筛选不重扫全目录，状态发布也不重算。
    val interfaces = remember(state.catalog, state.currentGroupId, state.quickOnly, filter) {
        recommendInterfaces(state.catalog, state.currentGroupId, state.quickOnly)
            .filter { filter.isBlank() || it.groupName.contains(filter, true) }
    }
    Column(modifier) {
        OutlinedTextField(filter, { filter = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("筛选接口") })
        Row {
            TextButton(onClick = {
                vm.setSelectedGroups(recommendInterfaces(state.catalog, state.currentGroupId, state.quickOnly)
                    .map { it.groupId }.toSet())
            }) { Text("全选接口") }
            TextButton(onClick = { vm.setSelectedGroups(emptySet()) }) { Text("清空") }
            TextButton(onClick = { vm.setSelectedGroups(setOf(state.currentGroupId)) }) { Text("只选当前接口") }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(interfaces, key = { it.groupId }) { info ->
                val checked = info.groupId in state.selectedGroupIds
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .toggleable(checked, role = Role.Checkbox, onValueChange = { value ->
                        vm.setSelectedGroups(
                            if (value) state.selectedGroupIds + info.groupId
                            else state.selectedGroupIds - info.groupId)
                    }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, null, Modifier.padding(end = 12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(info.groupName, style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${info.sourceCount} 个站源" + if (info.isCurrent) " · 当前使用" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { vm.setSelectedGroups(setOf(info.groupId)) }) { Text("只选它") }
                }
            }
            if (interfaces.isEmpty()) item {
                Text("没有匹配的接口", Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SingleSourcePicker(state: RecommendState, vm: RecommendViewModel, modifier: Modifier = Modifier) {
    var filter by rememberSaveable { mutableStateOf("") }
    val picked = state.singleSourceId.ifBlank { state.currentSourceId }
    val groups = remember(state.catalog, state.quickOnly, filter) {
        recommendEligibleSources(state.catalog, state.quickOnly).filter {
            filter.isBlank() || it.name.contains(filter, true) || it.groupName.contains(filter, true)
        }.groupBy { it.groupId }
    }
    Column(modifier) {
        OutlinedTextField(filter, { filter = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("筛选接口或站源") })
        LazyColumn(Modifier.fillMaxWidth()) {
            groups.forEach { (groupId, entries) ->
                item(key = "interface:$groupId") {
                    Text("${entries.first().groupName} (${entries.size})",
                        Modifier.padding(top = 14.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                items(entries, key = { it.id }) { source: SearchSource ->
                    val selected = source.id == picked
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 8.dp)
                        .selectable(selected, role = Role.RadioButton,
                            onClick = { vm.setSingleSource(source.id) }),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, null, Modifier.padding(end = 12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(source.name, style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(source.snapshot.kind + if (source.id == state.currentSourceId) " · 当前站源" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (groups.isEmpty()) item {
                Text("没有匹配的站源", Modifier.padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
