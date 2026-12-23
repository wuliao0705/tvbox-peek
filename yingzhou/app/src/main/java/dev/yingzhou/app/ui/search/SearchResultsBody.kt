package dev.yingzhou.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.home.CardSynopsisRules
import dev.yingzhou.app.ui.home.NightSailPanelShape
import dev.yingzhou.app.ui.medialist.*
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 搜索结果（优化20 聚合重做）：同名合并一卡多源，不再左栏逐源切换上下滑找。
 * 顶部吸顶区：搜索框、进度与每源状态汇总、来源筛选 chips（带条数/失败态）、
 * 排序 chips；下方聚合卡网格，点多源卡弹选源面板，点单源卡直达详情（09 口径）。
 * 全局搜索与播放器下方搜索共用；onResubmit 为空时（播放器内）保留 onEdit 回表单。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchResultsBody(
    state: PlayerSearchState,
    onMore: () -> Unit,
    onSourceMore: (List<String>) -> Unit,
    onCancel: () -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
    wallpaperThrough: Boolean = false,
    onResubmit: ((String) -> Unit)? = null,
    rewriteNotice: String? = null,
) {
    val (layout, setLayout) = rememberSearchResultLayout()
    var filter by rememberSaveable(state.keyword) { mutableStateOf("") }
    var showFilter by rememberSaveable(state.keyword) { mutableStateOf(false) }
    var draft by rememberSaveable(state.keyword) { mutableStateOf(state.keyword) }
    var sourceFilterId by rememberSaveable(state.keyword) { mutableStateOf<String?>(null) }
    var sortName by rememberSaveable(state.keyword) {
        mutableStateOf(SearchAggregateSort.RELEVANCE.name)
    }
    val sort = SearchAggregateSort.entries.firstOrNull { it.name == sortName }
        ?: SearchAggregateSort.RELEVANCE
    var picking by remember(state.keyword) { mutableStateOf<AggregatedSearchHit?>(null) }
    val gridState = remember(state.keyword) { LazyGridState() }
    val idle = !state.loading && !state.opening
    val page = searchPageColor(wallpaperThrough)
    val panel = searchPanelColor(wallpaperThrough)
    val totalItems = remember(state.groups) { state.groups.sumOf { it.items.size } }
    val summary = remember(state.groups) { searchSourceStatusSummary(state.groups) }
    // 聚合移出主线程（性能审计 P1-4）：多源每批到达都在 Default 线程重聚合+排序，
    // 组合只收成品列表；新一批算完前保留上一版结果，列表不闪空。换词重置。
    var aggregated by remember(state.keyword) {
        mutableStateOf<List<AggregatedSearchHit>>(emptyList()) }
    LaunchedEffect(state.groups, state.keyword, sourceFilterId, filter, sort) {
        aggregated = withContext(Dispatchers.Default) {
            aggregateSearchResults(state.keyword, state.groups, sourceFilterId, filter, sort)
        }
    }
    val filtering = filter.isNotBlank() || sourceFilterId != null
    val (bestMatch, restHits) = remember(aggregated, sort, filtering) {
        bestMatchSplit(aggregated, sort, filtering) }
    val failedIds = remember(state.groups) {
        state.groups.filter { !it.loading && it.error != null }.map { it.source.id }
    }
    val moreIds = remember(state.groups, sourceFilterId) {
        state.groups.filter {
            it.hasMore && (sourceFilterId == null || it.source.id == sourceFilterId)
        }.map { it.source.id }
    }
    val reducedMotion = rememberYzReducedMotion()
    // 优化55 横屏增列+限宽：按容器实宽算（播放器内嵌搜索是窄窗，
    // 不能拿整屏宽误增列），超宽收进 1240dp 居中，页头与网格同边距。
    val density = LocalDensity.current
    var containerWidthDp by remember { mutableIntStateOf(0) }
    val sidePadding = ShelfLayoutRules.sidePaddingDp(
        containerWidthDp, dev.yingzhou.app.ui.YzSpace.page.value.toInt(),
        ShelfLayoutRules.GRID_MAX_WIDTH_DP,
    ).dp

    Column(modifier.fillMaxWidth().background(page)
        .onSizeChanged { containerWidthDp = with(density) { it.width.toDp().value.toInt() } }) {
        Column(Modifier.fillMaxWidth().background(panel)
            .padding(start = sidePadding, end = sidePadding, top = 10.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onResubmit != null) {
                SearchQuery(draft, { draft = it.take(200) }, "输入片名、演员或导演",
                    Modifier.fillMaxWidth(),
                    onSubmit = { if (draft.isNotBlank()) onResubmit(draft.trim()) },
                    submitEnabled = draft.isNotBlank() && !state.opening,
                    wallpaperThrough = wallpaperThrough, onPanel = true)
            } else {
                Text(state.keyword.ifBlank { "搜索结果" },
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface)
            }
            // 无结果改写明示（自主想法04）：现在搜的不是原词必须说清。
            if (!rewriteNotice.isNullOrBlank()) Text(rewriteNotice,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    state.opening -> "正在打开所选来源…"
                    state.loading -> "正在搜索 ${state.searched}/${state.total} 个来源 · 已找到 $totalItems 条 · ${aggregated.size} 部"
                    state.cancelled -> "已取消，已有 $totalItems 条结果仍可点播"
                    else -> buildString {
                        append("已搜 ${state.searched}/${state.total} 个来源 · 共 $totalItems 条 · 合并为 ${aggregated.size} 部")
                        if (summary.failed > 0) append(" · ${summary.failed} 个失败")
                        if (summary.empty > 0) append(" · ${summary.empty} 个无结果")
                    }
                }, Modifier.weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.loading) TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                // 删冗余入口：已有结果时重试失败源/加载更多在页尾，顶栏不再重复摆重试。
                else if (aggregated.isEmpty()) TextButton(onClick = onRetry, enabled = idle && state.keyword.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (state.cancelled) "重新搜索" else "重试")
                }
            }
            if (!idle) LinearProgressIndicator(
                progress = {
                    if (state.total > 0) (state.searched.toFloat() / state.total).coerceIn(0f, 1f)
                    else 0f
                },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
            // 来源与排序合并一行横滑轨（大升级骨架）：来源 chips 在前、排序在后，
            // 布局/筛选固定右端；首屏工具行由三行收为一行，结果提前一屏。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LazyRow(Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (state.groups.size > 1) {
                        item(key = "chip-all") {
                            FilterChip(selected = sourceFilterId == null,
                                onClick = { sourceFilterId = null },
                                label = { Text("全部 $totalItems") },
                                modifier = Modifier.heightIn(min = 48.dp))
                        }
                        items(state.groups, key = { "chip:${it.source.id}" }) { group ->
                            val chosen = sourceFilterId == group.source.id
                            FilterChip(selected = chosen,
                                onClick = {
                                    sourceFilterId = if (chosen) null else group.source.id
                                },
                                label = {
                                    Text(buildString {
                                        append(dev.yingzhou.app.data.FriendlySourceName.of(group.source.name)
                                            .ifBlank { "未命名源" })
                                        append(when {
                                            group.loading -> " · 搜索中"
                                            group.error != null && group.items.isEmpty() -> " · 失败"
                                            else -> " · ${group.items.size}"
                                        })
                                    }, maxLines = 1)
                                },
                                leadingIcon = if (group.loading) {
                                    { CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp) }
                                } else null,
                                colors = if (group.error != null && group.items.isEmpty() && !chosen)
                                    FilterChipDefaults.filterChipColors(
                                        labelColor = MaterialTheme.colorScheme.error)
                                else FilterChipDefaults.filterChipColors(),
                                modifier = Modifier.heightIn(min = 48.dp))
                        }
                        item(key = "chip-divider") {
                            Box(Modifier.width(1.dp).height(24.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                    items(SearchAggregateSort.entries, key = { "sort:" + it.name }) { option ->
                        FilterChip(selected = sort == option,
                            onClick = { sortName = option.name },
                            label = { Text(option.label, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp))
                    }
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
        }

        state.error?.let { error ->
            Box(Modifier.fillMaxWidth().padding(horizontal = sidePadding, vertical = 8.dp)) {
                SearchStateCard(
                    title = "搜索没跑完", hint = error, panelColor = panel, error = true,
                    primaryLabel = "重新搜索",
                    onPrimary = if (idle && state.keyword.isNotBlank()) onRetry else null,
                    secondaryLabel = if (onEdit != null) "换个关键词或来源" else null,
                    onSecondary = onEdit,
                )
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            // 优化55：横屏增列（双列→3/4、三列→4/5），窄窗三列仍降双列。
            val effectiveColumns = if (layout == SearchResultLayout.THREE && maxWidth < 360.dp) 2
                else ShelfLayoutRules.searchColumns(maxWidth.value.toInt(), layout.columns)
            LazyVerticalGrid(columns = GridCells.Fixed(effectiveColumns), state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = sidePadding,
                    end = sidePadding, top = 10.dp,
                    bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (state.loading && state.groups.isEmpty() && state.error == null) {
                    items(count = layout.columns * 2, key = { "search-skeleton:$it" },
                        contentType = { "search-skeleton:${layout.preference}" }) {
                        SearchSkeletonCard(layout)
                    }
                }
                // 最佳匹配整宽横卡置顶（相关度首条），其余进网格；多源徽标/集数在卡内。
                bestMatch?.let { hit ->
                    item(key = "agg-best:${hit.key}", span = { GridItemSpan(maxLineSpan) },
                        contentType = { "search-best" }) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                dev.yingzhou.app.ui.YzWakeMark(height = 14.dp)
                                Text("最佳匹配", style = MaterialTheme.typography.labelLarge,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary)
                                if (hit.sourceCount > 1) Text("${hit.sourceCount} 个来源都有",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            AggregatedResultCard(hit, SearchResultLayout.LIST,
                                enabled = !state.opening, panelColor = panel,
                                onClick = {
                                    if (hit.variants.size > 1) picking = hit
                                    else onOpen(hit.primary)
                                })
                        }
                    }
                }
                items(restHits, key = { "agg:${it.key}" },
                    contentType = { "search-agg:${layout.preference}" }) { hit ->
                    Box(Modifier.animateItem(
                        fadeInSpec = if (reducedMotion) null
                            else YzMotion.enter(YzMotion.medium1),
                        placementSpec = null, fadeOutSpec = null)) {
                        AggregatedResultCard(hit, layout,
                            enabled = !state.opening, panelColor = panel,
                            onClick = {
                                if (hit.variants.size > 1) picking = hit
                                else onOpen(hit.primary)
                            })
                    }
                }
                if (aggregated.isEmpty() && !state.loading && state.error == null &&
                    state.keyword.isNotBlank()) item(key = "agg-empty",
                    span = { GridItemSpan(maxLineSpan) }) {
                    val failedHere = sourceFilterId != null &&
                        state.groups.firstOrNull { it.source.id == sourceFilterId }?.error != null
                    InlineEmptyState(
                        when {
                            failedHere -> "此来源搜索失败"
                            filtering -> "没有符合筛选的结果"
                            state.cancelled -> "搜索已取消"
                            else -> "没有匹配结果"
                        },
                        when {
                            failedHere -> "点下方重试此来源，或切回「全部」看其他来源的结果。"
                            filtering -> "清除筛选，或切回「全部」来源看看。"
                            else -> "试试缩短关键词、只搜片名的一部分，或扩大来源范围再搜。"
                        },
                        icon = dev.yingzhou.app.ui.appGlyph("search"),
                        actionLabel = when {
                            failedHere -> "重试此来源"
                            filtering -> "清除筛选"
                            onEdit != null -> "换个关键词或来源"
                            else -> "重新搜索"
                        },
                        onAction = when {
                            failedHere -> ({ sourceFilterId?.let { onSourceMore(listOf(it)) }; Unit })
                            filtering -> ({ filter = ""; sourceFilterId = null })
                            onEdit != null -> onEdit
                            else -> onRetry
                        })
                }
                item(key = "agg-footer", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (failedIds.isNotEmpty() && !state.loading) {
                            dev.yingzhou.app.ui.YzTonalButton(
                                label = "重试失败的 ${failedIds.size} 个来源",
                                onClick = { onSourceMore(failedIds) },
                                enabled = idle, modifier = Modifier.fillMaxWidth())
                        }
                        if (moreIds.isNotEmpty() && !state.loading) {
                            dev.yingzhou.app.ui.YzTonalButton(
                                label = if (sourceFilterId != null) "加载此来源的更多结果"
                                    else "加载更多结果（${moreIds.size} 个来源还有下一页）",
                                onClick = { onSourceMore(moreIds) },
                                enabled = idle, modifier = Modifier.fillMaxWidth())
                        }
                        if (state.hasMoreSources && !state.loading) {
                            dev.yingzhou.app.ui.YzTonalButton(
                                label = "搜索下一批来源", onClick = onMore, enabled = idle,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

    // 多源选源面板：每行一个来源的真实信息（集数/画质/备注），点行进详情选线路。
    picking?.let { hit ->
        ModalBottomSheet(onDismissRequest = { picking = null }) {
            Column(Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp)
                .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(hit.primary.vod.vodName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("${hit.sourceCount} 个来源有这部 · 选一个进详情看线路",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                hit.variants.forEach { (source, result) ->
                    val episodes = searchEpisodeCount(result.vod)
                    val quality = searchQualityLabel(result.vod)
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .clip(NightSailPanelShape)
                        .background(panel)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant
                            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border),
                            NightSailPanelShape)
                        .clickable(enabled = !state.opening) {
                            picking = null
                            onOpen(result)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(searchSourceLabel(source).ifBlank { source.name },
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            val detail = listOf(
                                normalizeSearchRemarks(result.vod.vodRemarks),
                                searchMetaLine(result.vod),
                            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                            if (detail.isNotBlank()) Text(detail, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (episodes > 0) SearchBadge("${episodes}集")
                        if (quality != null) SearchBadge(quality)
                        Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null,
                            Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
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

@Composable
private fun SearchSkeletonCard(layout: SearchResultLayout) {
    dev.yingzhou.app.ui.YzPosterSkeletonCard(
        list = layout == SearchResultLayout.LIST)
}

/** 小徽标：评分/来源数/集数/画质共用，玻璃描边不平涂。 */
@Composable
private fun SearchBadge(label: String, accent: Boolean = false) {
    Text(
        label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        color = if (accent) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = .10f))
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .35f),
                RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * 聚合结果卡：一部片一张卡。徽标只放真实信息——来源数、最多集数、
 * 明写画质、真实评分；多源卡底部明示「N 个来源 · 点选」，单源标注来源名。
 */
@Composable
private fun AggregatedResultCard(
    hit: AggregatedSearchHit,
    layout: SearchResultLayout,
    enabled: Boolean,
    panelColor: Color,
    onClick: () -> Unit,
) {
    val vod = hit.primary.vod
    val score = remember(vod.vodDoubanScore, vod.vodScore) { searchScoreLabel(vod) }
    val meta = remember(vod.vodYear, vod.vodArea, vod.typeName, vod.vodRemarks) {
        searchMetaLine(vod)
    }
    val sourceLabel = remember(hit.primarySource.groupName, hit.primarySource.name) {
        searchSourceLabel(hit.primarySource)
    }
    val badges = buildList {
        if (hit.sourceCount > 1) add("${hit.sourceCount}个来源" to true)
        if (hit.maxEpisodes > 0) add("${hit.maxEpisodes}集" to false)
        hit.qualityLabel?.let { add(it to false) }
        score?.let { add(it to false) }
    }
    val pressSource = remember { MutableInteractionSource() }
    Surface(onClick = onClick, enabled = enabled, interactionSource = pressSource,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .yzPressScale(pressSource, .97f)
            .alpha(if (enabled) 1f else 0.55f)
            .semantics {
                contentDescription = listOf(vod.vodName, meta,
                    if (hit.sourceCount > 1) "${hit.sourceCount}个来源" else sourceLabel)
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
            if (meta.isNotBlank()) Text(meta,
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 优化46：搜索卡标题下方简介两行真实数据，无简介隐藏。
            val synopsis = remember(vod.vodContent, vod.vodActor, vod.vodDirector, vod.vodName) {
                CardSynopsisRules.synopsis(vod)
            }
            if (synopsis.isNotBlank()) Text(synopsis,
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (badges.isNotEmpty()) Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                badges.take(3).forEach { (label, accent) -> SearchBadge(label, accent) }
            } else Spacer(Modifier.height(8.dp))
        } else Row(Modifier.padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.width(64.dp),
                dev.yingzhou.app.data.MediaBadges.of(vod.vodName, vod.vodRemarks))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                MediaTitle(vod.vodName)
                if (meta.isNotBlank()) Text(meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                // 优化46：列表行简介两行（无简介时规则回落主演/导演真实字段）。
                val rowSynopsis = remember(vod.vodContent, vod.vodActor, vod.vodDirector, vod.vodName) {
                    CardSynopsisRules.synopsis(vod)
                }
                if (rowSynopsis.isNotBlank()) Text(rowSynopsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    badges.forEach { (label, accent) -> SearchBadge(label, accent) }
                    if (hit.sourceCount == 1 && sourceLabel.isNotBlank()) Text(sourceLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (hit.variants.size > 1) Icon(
                dev.yingzhou.app.ui.appGlyph("chevron"), null,
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
