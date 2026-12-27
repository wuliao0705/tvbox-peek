package dev.yingzhou.app.ui.recommend

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzGhostButton
import dev.yingzhou.app.ui.YzGlassCard
import dev.yingzhou.app.ui.YzHairline
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzPrimaryButton
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzTonalButton
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedBrush
import dev.yingzhou.app.ui.yzSelectedEdgeBrush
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
    YzGlassCard(Modifier.fillMaxWidth(), contentPadding = YzSpace.cardPadding) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            YzWakeMark(height = 19.dp)
            Text("找播放源范围", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, maxLines = 1)
            Box(Modifier.weight(1f)) { YzHairline() }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
            RecommendSourceScope.entries.forEach { scope ->
                YzChip(scope.label, selected = state.sourceScope == scope,
                    onClick = { vm.setSourceScope(scope) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when {
                    state.catalogLoading && state.catalog.isEmpty() -> "正在读取接口目录…"
                    state.catalogError.isNotBlank() && state.catalog.isEmpty() ->
                        state.catalogError
                    state.catalog.isEmpty() -> state.sourceScope.hint
                    else -> summary
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (state.sourceScope in setOf(RecommendSourceScope.SINGLE_SOURCE,
                    RecommendSourceScope.SELECTED_INTERFACES, RecommendSourceScope.SELECTED_SOURCES)) {
                YzTonalButton("选择", onClick = { vm.loadCatalog(); picker = true },
                    icon = "filter")
            }
        }
        val colors = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(YzShape.prowControl)
            .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(1.dp, yzEdgeBrush(LocalThemeDark.current, colors.primary,
                colors.outlineVariant), YzShape.prowControl)
            .toggleable(state.quickOnly, role = Role.Checkbox, onValueChange = { vm.setQuickOnly(it) })
            .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(state.quickOnly, null)
            Column(Modifier.weight(1f)) {
                Text("仅快速搜索站源", style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium, maxLines = 1)
                Text("跳过慢站源，找源更快", style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant, maxLines = 1)
            }
            Box(Modifier.clip(YzShape.prowBadge)
                .background(if (state.quickOnly) yzSelectedBrush(colors.primary)
                    else androidx.compose.ui.graphics.SolidColor(colors.surfaceVariant.copy(alpha = .7f)))
                .padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(if (state.quickOnly) "开启" else "关闭",
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    color = if (state.quickOnly) colors.onPrimary else colors.onSurfaceVariant,
                    maxLines = 1)
            }
        }
    }
    }
    if (picker) RecommendSourcePickerSheet(state, vm) { picker = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecommendSourcePickerSheet(state: RecommendState, vm: RecommendViewModel, onDone: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDone, shape = YzShape.prowSheet) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp)
            .navigationBarsPadding().padding(horizontal = YzSpace.page, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                YzWakeMark(height = 22.dp)
                Column(Modifier.weight(1f)) {
                    Text(state.sourceScope.label, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(state.sourceScope.hint, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                YzIconButton("close", "关闭选择", onDone)
            }
            YzHairline()
            when {
                state.catalogLoading && state.catalog.isEmpty() ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("正在读取接口目录…", style = MaterialTheme.typography.bodyMedium)
                    }
                state.catalog.isEmpty() -> Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        state.catalogError.ifBlank {
                            "没有可搜索的接口，请先在接口管理里添加或启用接口。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.catalogError.isNotBlank())
                            MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.catalogError.isNotBlank()) {
                        YzTonalButton("重试读取目录",
                            onClick = { vm.loadCatalog(force = true) },
                            icon = "refresh")
                    }
                }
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
                YzPrimaryButton("完成", onClick = onDone,
                    modifier = Modifier.fillMaxWidth(), icon = "check")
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
            shape = YzShape.prowControl,
            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null,
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            placeholder = { Text("筛选接口") })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            YzGhostButton("全选接口", onClick = {
                vm.setSelectedGroups(recommendInterfaces(state.catalog, state.currentGroupId, state.quickOnly)
                    .map { it.groupId }.toSet())
            })
            YzGhostButton("清空", onClick = { vm.setSelectedGroups(emptySet()) })
            YzGhostButton("只选当前接口",
                onClick = { vm.setSelectedGroups(setOf(state.currentGroupId)) })
            Spacer(Modifier.weight(1f))
            Box(Modifier.clip(YzShape.prowBadge)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .75f))
                .padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text("已选 ${state.selectedGroupIds.size}",
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1)
            }
        }
        LazyColumn(Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
            items(interfaces, key = { it.groupId }) { info ->
                val checked = info.groupId in state.selectedGroupIds
                val colors = MaterialTheme.colorScheme
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .then(if (checked) Modifier.shadow(YzElevation.selected,
                        YzShape.prowControl, clip = false,
                        ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                        spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
                    .clip(YzShape.prowControl)
                    .background(if (checked) Brush.linearGradient(listOf(
                            colors.primaryContainer.copy(alpha = .92f),
                            colors.primaryContainer.copy(alpha = .55f)))
                        else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                    .border(1.dp, if (checked) yzSelectedEdgeBrush(colors.primary)
                        else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                            colors.outlineVariant), YzShape.prowControl)
                    .toggleable(checked, role = Role.Checkbox, onValueChange = { value ->
                        vm.setSelectedGroups(
                            if (value) state.selectedGroupIds + info.groupId
                            else state.selectedGroupIds - info.groupId)
                    })
                    .padding(start = 6.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked, null)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(info.groupName, style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false))
                            if (info.isCurrent) Box(Modifier.clip(YzShape.prowBadge)
                                .background(yzSelectedBrush(colors.primary))
                                .padding(horizontal = 7.dp, vertical = 2.dp)) {
                                Text("当前", style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold, color = colors.onPrimary,
                                    maxLines = 1)
                            }
                        }
                        Text("${info.sourceCount} 个站源",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (checked) colors.primary else colors.onSurfaceVariant)
                    }
                    YzGhostButton("只选它",
                        onClick = { vm.setSelectedGroups(setOf(info.groupId)) })
                }
            }
            if (interfaces.isEmpty()) item {
                dev.yingzhou.app.ui.InlineEmptyState("没有匹配的接口",
                    "换个关键词，或清空筛选看全部接口。",
                    icon = dev.yingzhou.app.ui.appGlyph("search"))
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
            shape = YzShape.prowControl,
            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null,
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            placeholder = { Text("筛选接口或站源") })
        LazyColumn(Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
            groups.forEach { (groupId, entries) ->
                item(key = "interface:$groupId") {
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        YzWakeMark(height = 17.dp)
                        Text(entries.first().groupName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        Box(Modifier.clip(YzShape.prowBadge)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .75f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)) {
                            Text("${entries.size}", style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary, maxLines = 1)
                        }
                        Box(Modifier.weight(1f)) { YzHairline() }
                    }
                }
                items(entries, key = { it.id }) { source: SearchSource ->
                    val selected = source.id == picked
                    val colors = MaterialTheme.colorScheme
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .then(if (selected) Modifier.shadow(YzElevation.selected,
                            YzShape.prowControl, clip = false,
                            ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                            spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
                        .clip(YzShape.prowControl)
                        .background(if (selected) Brush.linearGradient(listOf(
                                colors.primaryContainer.copy(alpha = .92f),
                                colors.primaryContainer.copy(alpha = .55f)))
                            else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                        .border(1.dp, if (selected) yzSelectedEdgeBrush(colors.primary)
                            else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                                colors.outlineVariant), YzShape.prowControl)
                        .selectable(selected, role = Role.RadioButton,
                            onClick = { vm.setSingleSource(source.id) })
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        Box(Modifier.size(36.dp).clip(YzShape.prowBadge)
                            .background(if (selected) yzSelectedBrush(colors.primary)
                                else androidx.compose.ui.graphics.SolidColor(colors.surfaceContainerHigh.copy(alpha = .7f))),
                            contentAlignment = Alignment.Center) {
                            Icon(dev.yingzhou.app.ui.appGlyph(
                                if (selected) "check" else "source"), null,
                                Modifier.size(18.dp),
                                tint = if (selected) colors.onPrimary
                                    else colors.onSurfaceVariant)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(source.name, style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(source.snapshot.kind +
                                if (source.id == state.currentSourceId) " · 当前站源" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.primary
                                    else colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (selected) Text("已选", style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold, color = colors.primary, maxLines = 1)
                    }
                }
            }
            if (groups.isEmpty()) item {
                dev.yingzhou.app.ui.InlineEmptyState("没有匹配的站源",
                    "换个关键词，或清空筛选看全部站源。",
                    icon = dev.yingzhou.app.ui.appGlyph("search"))
            }
        }
    }
}
