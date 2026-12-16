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
    Column(modifier.fillMaxWidth().background(page)) {
        // One continuous layer behind the keyword, controls and progress summary.
        Column(Modifier.fillMaxWidth().background(panel)) {
            Text(state.keyword.ifBlank { "搜索结果" }, Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("结果", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onEdit != null) MediaAction(dev.yingzhou.app.ui.appGlyph("edit"), "修改关键词和来源", enabled = !state.opening, onClick = onEdit)
                MediaAction(dev.yingzhou.app.ui.appGlyph("filter"), if (showFilter) "收起本地筛选" else "筛选片名或来源",
                    tint = if (filter.isNotBlank() || showFilter) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant) {
                    showFilter = !showFilter
                }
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
            }
            if (showFilter || filter.isNotBlank()) SearchQuery(filter, { filter = it.take(200) }, "本地筛选片名或来源",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                wallpaperThrough = wallpaperThrough, onPanel = true)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    state.opening -> "正在打开所选来源…"
                    state.loading -> "正在搜索 ${state.searched}/${state.total} 个来源"
                    state.cancelled -> "已取消，已有结果仍可点播"
                    else -> "已搜索 ${state.searched}/${state.total} 个来源"
                }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.loading) TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                else TextButton(onClick = onRetry, enabled = idle && state.keyword.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.cancelled) "重新搜索" else "重试")
                }
            }
            if (!idle) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyVerticalGrid(columns = GridCells.Fixed(layout.columns), state = gridState,
            modifier = Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.error?.let { error -> item(key = "search-error", span = { GridItemSpan(maxLineSpan) }) { SearchResultNote(error, panelColor = panel, error = true) } }
            var visibleGroups = 0
            state.groups.forEach { group ->
                val source = group.source
                val matches = filter.isBlank() || source.name.contains(filter, true) || source.groupName.contains(filter, true)
                val visible = if (matches) group.items else group.items.filter { it.vod.vodName.contains(filter, true) }
                if (!matches && visible.isEmpty()) return@forEach
                visibleGroups++
                item(key = "group:${source.id}", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().background(panel)
                        .padding(top = 8.dp, bottom = 2.dp)) {
                        MediaDivider(Modifier.padding(bottom = 12.dp))
                        Text(listOf(source.groupName, source.name).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${visible.size} 个结果" + if (group.page > 0) " · 第 ${group.page} 页" else "",
                            Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (group.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                        group.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (!group.loading && group.error == null && group.items.isEmpty()) InlineEmptyState(
                            "此来源没有匹配结果", "其他来源可能有，继续往下看或换个关键词。",
                            icon = dev.yingzhou.app.ui.appGlyph("search"),
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
                items(visible, key = { it.key }, contentType = { layout.preference }) { result ->
                    SearchResultCard(result, layout, enabled = !state.opening,
                        panelColor = panel, onClick = { onOpen(result) })
                }
                if (group.hasMore || group.error != null) item(key = "more:${source.id}", span = { GridItemSpan(maxLineSpan) }) {
                    TextButton(onClick = { onSourceMore(source.id) }, enabled = idle, modifier = Modifier.fillMaxWidth().background(panel).heightIn(min = 48.dp)) {
                        Text(if (group.error != null) "重试此来源" else "加载此来源的更多结果")
                    }
                }
            }
            if (visibleGroups == 0 && filter.isNotBlank()) item(key = "filter-empty", span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().background(panel).padding(10.dp)) {
                    InlineEmptyState(
                        "没有符合筛选的结果", "清空筛选即可看到全部来源的结果。",
                        icon = dev.yingzhou.app.ui.appGlyph("filter"),
                        actionLabel = "清空筛选", onAction = { filter = "" })
                }
            }
            item(key = "next-batch", span = { GridItemSpan(maxLineSpan) }) {
                if (state.hasMoreSources) TextButton(onClick = onMore, enabled = idle, colors = ButtonDefaults.textButtonColors(containerColor = panel),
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
    Text(text, Modifier.fillMaxWidth().background(panelColor).padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}
