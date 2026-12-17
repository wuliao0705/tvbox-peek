package dev.yingzhou.app.ui.search

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.foundation.background
import dev.yingzhou.app.ui.player.*
import dev.yingzhou.app.ui.InlineEmptyState

/** A single bounded scroll owner for global search and the area below the player. */
@Composable
internal fun SearchResultsBody(
    state: PlayerSearchState,
    onMore: () -> Unit,
    onSourceMore: (String) -> Unit,
    onCancel: () -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    wallpaperThrough: Boolean = false,
) {
    val (layout, setLayout) = rememberSearchResultLayout()
    var filter by rememberSaveable(state.keyword) { mutableStateOf("") }
    var showFilter by rememberSaveable(state.keyword) { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val idle = !state.loading && !state.opening
    val page = searchPageColor(wallpaperThrough)
    val panel = searchPanelColor(wallpaperThrough)
    // 过滤结果只在结果或筛选词变化时重算，找源状态发布时不重复遍历所有条目。
    val visibleGroups = remember(state.groups, filter) {
        state.groups.mapNotNull { group ->
            val source = group.source
            val sourceMatches = filter.isBlank() ||
                source.name.contains(filter, true) || source.groupName.contains(filter, true)
            val visible = if (sourceMatches) group.items
                else group.items.filter { it.vod.vodName.contains(filter, true) }
            if (!sourceMatches && visible.isEmpty()) null else group to visible
        }
    }
    Column(modifier.fillMaxWidth().background(page)) {
        // 头部三层：关键词 / 状态进度 / 视图与筛选控件。
        // 旧版「结果 + 筛选图标 + 1/2/3」挤一行，看不懂也不好点。
        Column(Modifier.fillMaxWidth().background(panel)
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(state.keyword.ifBlank { "搜索结果" }, Modifier.weight(1f),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                if (onEdit != null) MediaAction(dev.yingzhou.app.ui.appGlyph("edit"), "修改关键词和来源", enabled = !state.opening, onClick = onEdit)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    state.opening -> "正在打开所选来源…"
                    state.loading -> "正在搜索 ${state.searched}/${state.total} 个来源"
                    state.cancelled -> "已取消，已有结果仍可点播"
                    else -> "已搜索 ${state.searched}/${state.total} 个来源 · 共 ${state.groups.sumOf { it.items.size }} 条"
                }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.loading) TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                else TextButton(onClick = onRetry, enabled = idle && state.keyword.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.cancelled) "重新搜索" else "重试")
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MediaLayoutPicker(
                    layout = when (layout) {
                        SearchResultLayout.LIST -> MediaListLayout.ONE
                        SearchResultLayout.CARDS -> MediaListLayout.TWO
                        SearchResultLayout.THREE -> MediaListLayout.THREE
                    },
                    onLayoutChange = { value -> setLayout(when (value) {
                        MediaListLayout.ONE -> SearchResultLayout.LIST
                        MediaListLayout.TWO -> SearchResultLayout.CARDS
                        MediaListLayout.THREE -> SearchResultLayout.THREE
                    }) },
                )
                Spacer(Modifier.weight(1f))
                // 筛选是带文字的开关，不再只剩一个图标猜用途。
                FilterChip(selected = showFilter || filter.isNotBlank(),
                    onClick = { showFilter = !showFilter },
                    label = { Text(if (filter.isNotBlank()) "筛选中" else "筛选") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("filter"), null,
                        Modifier.size(16.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            if (showFilter || filter.isNotBlank()) SearchQuery(filter, { filter = it.take(200) }, "本地筛选片名或来源",
                Modifier.fillMaxWidth(),
                wallpaperThrough = wallpaperThrough, onPanel = true)
            if (!idle) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyVerticalGrid(columns = GridCells.Fixed(layout.columns), state = gridState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.error?.let { error ->
                item(key = "search-error", span = { GridItemSpan(maxLineSpan) }) {
                    SearchResultNote(error, panelColor = panel, error = true)
                }
            }
            if (state.loading && state.groups.isEmpty() && state.error == null) {
                items(count = 3, key = { "search-skeleton:$it" }, contentType = { "search-skeleton" }) {
                    Column {
                        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                            .background(MaterialTheme.colorScheme.surfaceVariant))
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth(.82f).height(12.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant))
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth(.55f).height(10.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .7f)))
                    }
                }
            }
            visibleGroups.forEach { (group, visible) ->
                val source = group.source
                item(key = "group:${source.id}", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().background(panel)
                        .padding(top = 12.dp, bottom = 4.dp)) {
                        MediaDivider(Modifier.padding(bottom = 12.dp))
                        Text(listOf(source.groupName, source.name).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${visible.size} 个结果" + if (group.page > 0) " · 第 ${group.page} 页" else "",
                            Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (group.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                        group.error?.let {
                            Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (!group.loading && group.error == null && group.items.isEmpty()) InlineEmptyState(
                            "此来源没有匹配结果", "其他来源可能有，继续往下看或换个关键词。",
                            icon = dev.yingzhou.app.ui.appGlyph("search"),
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
                items(visible, key = { "${source.id}:${it.key}" },
                    contentType = { "search-result:${layout.preference}" }) { result ->
                    SearchResultCard(result, layout, enabled = !state.opening,
                        panelColor = panel, onClick = { onOpen(result) })
                }
                if (group.hasMore || group.error != null) item(key = "more:${source.id}", span = { GridItemSpan(maxLineSpan) }) {
                    TextButton(onClick = { onSourceMore(source.id) }, enabled = idle,
                        modifier = Modifier.fillMaxWidth().background(panel).heightIn(min = 48.dp)) {
                        Text(if (group.error != null) "重试此来源" else "加载此来源的更多结果")
                    }
                }
            }
            if (visibleGroups.isEmpty() && filter.isNotBlank()) item(key = "filter-empty", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().background(panel).padding(10.dp)) {
                    InlineEmptyState(
                        "没有符合筛选的结果", "清空筛选即可看到全部来源的结果。",
                        icon = dev.yingzhou.app.ui.appGlyph("filter"),
                        actionLabel = "清空筛选", onAction = { filter = "" })
                }
            }
            item(key = "next-batch", span = { GridItemSpan(maxLineSpan) }) {
                if (state.hasMoreSources) TextButton(onClick = onMore, enabled = idle,
                    colors = ButtonDefaults.textButtonColors(containerColor = panel),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("搜索下一批来源") }
                else if (state.groups.isEmpty() && !state.loading && state.error == null)
                    SearchResultNote(if (state.cancelled) "搜索已取消，可重新搜索。" else "没有匹配结果，可修改关键词或来源。", panelColor = panel)
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    result: SourceSearchResult,
    layout: SearchResultLayout,
    enabled: Boolean,
    panelColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    val vod = result.vod
    Surface(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = androidx.compose.ui.graphics.RectangleShape,
        color = panelColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp, shadowElevation = 0.dp) {
        if (layout == SearchResultLayout.CARDS || layout == SearchResultLayout.THREE) Column {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.fillMaxWidth(),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Text(vod.vodName, Modifier.fillMaxWidth().padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(vod.subtitle.ifBlank { vod.typeName }, Modifier.fillMaxWidth().padding(top = 2.dp).heightIn(min = 28.dp),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        } else Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.width(64.dp),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Column(Modifier.weight(1f)) {
                MediaTitle(vod.vodName)
                MediaCaption(vod.subtitle)
                MediaCaption(vod.typeName)
            }
        }
    }
}

@Composable
private fun SearchResultNote(
    text: String,
    panelColor: androidx.compose.ui.graphics.Color,
    error: Boolean = false,
) {
    Text(text, Modifier.fillMaxWidth().background(panelColor).padding(vertical = 12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}
