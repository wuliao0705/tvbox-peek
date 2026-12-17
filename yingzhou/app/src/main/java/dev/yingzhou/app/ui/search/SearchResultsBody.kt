package dev.yingzhou.app.ui.search

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.home.NightSailCardShape
import dev.yingzhou.app.ui.home.NightSailKeyShape
import dev.yingzhou.app.ui.home.NightSailPanelShape
import dev.yingzhou.app.ui.home.NightShelfHeader
import dev.yingzhou.app.ui.home.NightWake
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.player.*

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
    // 换词即换一轮结果：滚动位必须归零，否则新结果停在旧列表深处像串台。
    val gridState = remember(state.keyword) { LazyGridState() }
    val idle = !state.loading && !state.opening
    val page = searchPageColor(wallpaperThrough)
    val panel = searchPanelColor(wallpaperThrough)
    // 过滤结果只在结果或筛选词变化时重算，找源状态发布时不重复遍历所有条目。
    val visibleGroups = remember(state.groups, filter) {
        visibleSearchGroups(state.groups, filter)
    }
    val totalItems = remember(state.groups) { state.groups.sumOf { it.items.size } }
    val visibleItems = remember(visibleGroups) { visibleGroups.sumOf { it.second.size } }
    val filtering = filter.isNotBlank()

    Column(modifier.fillMaxWidth().background(page)) {
        // 头部三层：关键词 / 状态进度 / 视图与筛选控件。
        Column(Modifier.fillMaxWidth().background(panel)
            .padding(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(state.keyword.ifBlank { "搜索结果" },
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface)
                    NightWake(Modifier.width(56.dp).height(9.dp),
                        color = MaterialTheme.colorScheme.primary)
                }
                // 「改词」高频带文字胶囊落右端拇指区，不再是小图标猜用途。
                if (onEdit != null) Row(
                    Modifier.heightIn(min = 48.dp)
                        .clip(NightSailKeyShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .8f))
                        .then(if (!state.opening) Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onEdit) else Modifier)
                        .semantics { contentDescription = "修改关键词和来源" }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(dev.yingzhou.app.ui.appGlyph("edit"), null, Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onSurface)
                    Text("改词", style = MaterialTheme.typography.labelLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    state.opening -> "正在打开所选来源…"
                    state.loading -> "正在搜索 ${state.searched}/${state.total} 个来源 · 已找到 $totalItems 条"
                    state.cancelled -> "已取消，已有 $totalItems 条结果仍可点播"
                    filtering -> "筛选后 $visibleItems 条 · 共 $totalItems 条（已搜 ${state.searched}/${state.total} 个来源）"
                    else -> "已搜索 ${state.searched}/${state.total} 个来源 · 共 $totalItems 条"
                }, Modifier.weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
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
                // 按键重排：布局切换低频靠左，筛选高频靠右端拇指区、带文字。
                FilterChip(selected = showFilter || filtering,
                    onClick = { showFilter = !showFilter },
                    label = { Text(if (filtering) "筛选中" else "筛选") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("filter"), null,
                        Modifier.size(16.dp)) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            if (showFilter || filtering) SearchQuery(filter, { filter = it.take(200) }, "本地筛选片名或来源",
                Modifier.fillMaxWidth(),
                wallpaperThrough = wallpaperThrough, onPanel = true)
            if (!idle) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyVerticalGrid(columns = GridCells.Fixed(layout.columns), state = gridState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 12.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            state.error?.let { error ->
                item(key = "search-error", span = { GridItemSpan(maxLineSpan) }) {
                    SearchStateCard(
                        title = "搜索没跑完",
                        hint = error,
                        panelColor = panel,
                        error = true,
                        primaryLabel = "重新搜索",
                        onPrimary = if (idle && state.keyword.isNotBlank()) onRetry else null,
                        secondaryLabel = if (onEdit != null) "换个关键词或来源" else null,
                        onSecondary = onEdit,
                    )
                }
            }
            if (state.loading && state.groups.isEmpty() && state.error == null) {
                // 骨架跟随当前布局：列表是横条、双列/三列是海报卡，数量铺满两行。
                val skeletonCount = layout.columns * 2
                items(count = skeletonCount, key = { "search-skeleton:$it" },
                    contentType = { "search-skeleton:${layout.preference}" }) {
                    SearchSkeletonCard(layout)
                }
            }
            visibleGroups.forEachIndexed { groupIndex, (group, visible) ->
                val source = group.source
                item(key = "group:${source.id}", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth()
                        .padding(top = 12.dp, bottom = 4.dp)) {
                        // 夜航编号组头：来源序号+大字名，加载指示靠右。
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                NightShelfHeader(
                                    index = groupIndex,
                                    title = searchSourceLabel(source).ifBlank { source.name },
                                )
                            }
                            if (group.loading) CircularProgressIndicator(
                                Modifier.size(18.dp), strokeWidth = 2.dp)
                        }
                        Text(buildString {
                            append("${visible.size} 个结果")
                            if (filtering && visible.size != group.items.size) {
                                append("（本来源共 ${group.items.size} 个）")
                            }
                            if (group.page > 0) {
                                append(" · 第 ${group.page} 页")
                                if (group.pageCount > group.page) append(" / 共 ${group.pageCount} 页")
                            }
                        }, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (group.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
                        group.error?.let { groupError ->
                            Row(Modifier.fillMaxWidth().padding(top = 4.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(groupError, Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                // 重试就在出错处，不必滚到组尾去找。
                                TextButton(onClick = { onSourceMore(source.id) },
                                    enabled = idle,
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text("重试此来源")
                                }
                            }
                        }
                        if (!group.loading && group.error == null && group.items.isEmpty()) InlineEmptyState(
                            "此来源没有匹配结果", "其他来源可能有，继续往下看或换个关键词。",
                            icon = dev.yingzhou.app.ui.appGlyph("search"),
                            modifier = Modifier.padding(top = 8.dp))
                    }
                }
                items(visible, key = { "${source.id}:${it.key}" },
                    contentType = { "search-result:${layout.preference}" }) { result ->
                    SearchResultCard(result, source, layout, enabled = !state.opening,
                        panelColor = panel, onClick = { onOpen(result) })
                }
                if (group.hasMore) item(key = "more:${source.id}", span = { GridItemSpan(maxLineSpan) }) {
                    dev.yingzhou.app.ui.YzTonalButton(
                        label = if (group.loading) "正在加载更多…" else "加载此来源的更多结果",
                        onClick = { onSourceMore(source.id) },
                        enabled = idle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (visibleGroups.isEmpty() && filtering && !state.loading) item(key = "filter-empty", span = { GridItemSpan(maxLineSpan) }) {
                InlineEmptyState(
                    "没有符合筛选的结果", "清空筛选即可看到全部来源的结果。",
                    icon = dev.yingzhou.app.ui.appGlyph("filter"),
                    actionLabel = "清空筛选", onAction = { filter = "" })
            }
            item(key = "next-batch", span = { GridItemSpan(maxLineSpan) }) {
                when {
                    state.hasMoreSources && !state.loading -> dev.yingzhou.app.ui.YzTonalButton(
                        label = "搜索下一批来源",
                        onClick = onMore,
                        enabled = idle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    // 空结果给明确下一步：换词/换源或原样重搜，不留一句死文案。
                    state.groups.isEmpty() && !state.loading && state.error == null &&
                        state.keyword.isNotBlank() -> SearchStateCard(
                        title = if (state.cancelled) "搜索已取消" else "没有匹配结果",
                        hint = if (state.cancelled) {
                            "可以重新搜索，或换个关键词、扩大来源范围再试。"
                        } else {
                            "试试缩短关键词、只搜片名的一部分，或切到「全部来源」再搜。"
                        },
                        panelColor = panel,
                        primaryLabel = if (onEdit != null) "换个关键词或来源" else "重新搜索",
                        onPrimary = onEdit ?: if (idle) onRetry else null,
                        secondaryLabel = if (onEdit != null) "原样重新搜索" else null,
                        onSecondary = if (idle) onRetry else null,
                    )
                    state.groups.isNotEmpty() && !state.loading && !state.hasMoreSources &&
                        !filtering -> Text(
                        "已搜完 ${state.searched}/${state.total} 个来源 · 共 $totalItems 条",
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 空/错状态卡：标题+说明+下一步按钮，玻璃面板与结果卡同面。 */
@Composable
private fun SearchStateCard(
    title: String,
    hint: String,
    panelColor: Color,
    error: Boolean = false,
    primaryLabel: String? = null,
    onPrimary: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()
        .clip(NightSailPanelShape)
        .background(panelColor)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border),
            NightSailPanelShape)
        .padding(dev.yingzhou.app.ui.YzSpace.cardPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            color = if (error) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface)
        Text(hint, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (primaryLabel != null && onPrimary != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                dev.yingzhou.app.ui.YzPrimaryButton(primaryLabel, onPrimary)
                if (secondaryLabel != null && onSecondary != null) {
                    dev.yingzhou.app.ui.YzGhostButton(secondaryLabel, onSecondary)
                }
            }
        }
    }
}

/** 加载骨架：呼吸透明度，海报位与文字行与真卡同构。 */
@Composable
private fun SearchSkeletonCard(layout: SearchResultLayout) {
    val transition = rememberInfiniteTransition(label = "search-skeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f, targetValue = 0.9f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "search-skeleton-alpha",
    )
    val block = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = pulse)
    if (layout == SearchResultLayout.LIST) {
        Row(Modifier.fillMaxWidth().alpha(0.9f),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(64.dp).aspectRatio(2f / 3f)
                .clip(NightSailCardShape)
                .background(block))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.fillMaxWidth(.8f).height(14.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
                Box(Modifier.fillMaxWidth(.5f).height(11.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
                Box(Modifier.fillMaxWidth(.35f).height(11.dp)
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
            }
        }
    } else {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(NightSailCardShape)
                .background(block))
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(.82f).height(12.dp)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth(.55f).height(10.dp)
                .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)).background(block))
        }
    }
}

/** 评分小牌：豆瓣分优先，无真实评分不显示（不编造）。 */
@Composable
private fun SearchScoreChip(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun SearchResultCard(
    result: SourceSearchResult,
    source: SearchSource,
    layout: SearchResultLayout,
    enabled: Boolean,
    panelColor: Color,
    onClick: () -> Unit,
) {
    val vod = result.vod
    val score = remember(vod.vodDoubanScore, vod.vodScore) { searchScoreLabel(vod) }
    val meta = remember(vod.vodYear, vod.vodArea, vod.typeName, vod.vodRemarks) {
        searchMetaLine(vod)
    }
    val sourceLabel = remember(source.groupName, source.name) { searchSourceLabel(source) }
    // 沉浸式卡面：大圆角 + 轻阴影，海报与文字收进同一张卡。
    Surface(onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.55f)
            .semantics {
                contentDescription = listOf(vod.vodName, score ?: "", meta, sourceLabel)
                    .filter { it.isNotBlank() }.joinToString("，")
            },
        shape = NightSailPanelShape,
        color = panelColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 1.dp, shadowElevation = 3.dp) {
        if (layout == SearchResultLayout.CARDS || layout == SearchResultLayout.THREE) Column {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.fillMaxWidth(),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Text(vod.vodName, Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 8.dp),
                style = MaterialTheme.typography.bodyMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (score != null) SearchScoreChip(score)
                if (meta.isNotBlank()) Text(meta, Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // 来源标注落到每张卡：滚离组头、筛选后仍知道是哪家源。
            if (sourceLabel.isNotBlank()) Text(sourceLabel,
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Spacer(Modifier.height(8.dp))
        } else Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.width(64.dp),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                MediaTitle(vod.vodName)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (score != null) SearchScoreChip(score)
                    if (meta.isNotBlank()) Text(meta, Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (vod.vodActor.isNotBlank()) Text(vod.vodActor,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sourceLabel.isNotBlank()) Text(sourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
