package dev.yingzhou.app.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
 * 排序 chips；下方聚合卡网格，点多源卡弹选源面板，点单源卡直接进播放。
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
    // 独立搜索页左站源栏恒显示；播放器内嵌搜索窄窗才按宽度决定。
    alwaysShowSourceRail: Boolean = false,
    // 搜索框显示当前词：引擎 keyword 为准，表单词兜底（进页时序下引擎词可能晚一帧）。
    currentKeyword: String = "",
) {
    val (layout, setLayout) = rememberSearchResultLayout()
    var filter by remember(state.keyword) { mutableStateOf("") }
    var showFilter by remember(state.keyword) { mutableStateOf(false) }
    val effectiveKeyword = state.keyword.ifBlank { currentKeyword }
    var draft by remember(effectiveKeyword) { mutableStateOf(effectiveKeyword) }
    // 当前词晚到/改写重试换词时同步进搜索框；用户已打字不覆盖。
    LaunchedEffect(effectiveKeyword) {
        if (draft.isBlank() && effectiveKeyword.isNotBlank()) draft = effectiveKeyword
    }
    var sourceFilterId by remember(state.keyword) { mutableStateOf<String?>(null) }
    var matchModeName by remember(state.keyword) {
        mutableStateOf(SearchMatchMode.FUZZY.name)
    }
    val matchMode = SearchMatchMode.entries.firstOrNull { it.name == matchModeName }
        ?: SearchMatchMode.FUZZY
    var sortName by remember(state.keyword) {
        mutableStateOf(SearchAggregateSort.RELEVANCE.name)
    }
    val sort = SearchAggregateSort.entries.firstOrNull { it.name == sortName }
        ?: SearchAggregateSort.RELEVANCE
    var picking by remember(state.keyword) { mutableStateOf<AggregatedSearchHit?>(null) }
    // 同词重搜/换范围时旧选源面板必须关：面板里的 variants 是上一轮
    // 结果，留着点会打开已作废的源（串词/串源）。
    LaunchedEffect(state.loading) { if (state.loading) picking = null }
    val gridState = remember(state.keyword) { LazyGridState() }
    val idle = !state.loading && !state.opening
    val page = searchPageColor(wallpaperThrough)
    val panel = searchPanelColor(wallpaperThrough)
    val totalItems = remember(state.groups) { state.groups.sumOf { it.items.size } }
    val summary = remember(state.groups) { searchSourceStatusSummary(state.groups) }
    // 聚合移出主线程（性能审计 P1-4）：多源每批到达都在 Default 线程重聚合+排序，
    // 组合只收成品列表；新一批算完前保留上一版结果，列表不闪空。换词重置。
    // 同词换范围/重试时旧源筛选可能已不在本轮组里：搜完仍指着
    // 不存在的源会把结果全滤空。组齐且非加载时自清失效筛选；
    // 加载中组还没到齐，不提前清用户刚点的源。
    LaunchedEffect(state.groups, state.loading, sourceFilterId) {
        val id = sourceFilterId
        if (id != null && !state.loading && state.groups.isNotEmpty() &&
            state.groups.none { it.source.id == id }) sourceFilterId = null
    }
    var aggregated by remember(state.keyword) {
        mutableStateOf<List<AggregatedSearchHit>>(emptyList()) }
    LaunchedEffect(state.groups, state.keyword, sourceFilterId, filter, sort) {
        // 新一轮组为空（同词重搜/换范围）立刻清旧聚合，不让上一轮
        // 结果在新搜索下闪现；有组时仍保留上一版等新聚合算完。
        if (state.groups.isEmpty()) aggregated = emptyList()
        aggregated = withContext(Dispatchers.Default) {
            aggregateSearchResults(state.keyword, state.groups, sourceFilterId, filter, sort)
        }
    }
    val filtering = filter.isNotBlank() || sourceFilterId != null ||
        matchMode == SearchMatchMode.EXACT
    val visibleAggregated = remember(aggregated, matchMode) {
        filterSearchMatchMode(aggregated, matchMode)
    }
    val (bestMatch, restHits) = remember(visibleAggregated, sort, filtering) {
        bestMatchSplit(visibleAggregated, sort, filtering) }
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
    val showRail = SearchSourceRailSpec.showRail(
        containerWidthDp, state.groups.size, alwaysShowSourceRail)
    val sidePadding = ShelfLayoutRules.sidePaddingDp(
        containerWidthDp, dev.yingzhou.app.ui.YzSpace.page.value.toInt(),
        ShelfLayoutRules.GRID_MAX_WIDTH_DP,
    ).dp

    Column(modifier.fillMaxWidth().background(page)
        .onSizeChanged { containerWidthDp = with(density) { it.width.toDp().value.toInt() } }) {
        Column(Modifier.fillMaxWidth().background(panel)
            .padding(start = sidePadding, end = sidePadding, top = 8.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (onResubmit != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchQuery(draft, { draft = it.take(200) }, "输入片名、演员或导演",
                        Modifier.weight(1f),
                        onSubmit = { if (draft.isNotBlank()) onResubmit(draft.trim()) },
                        submitEnabled = draft.isNotBlank() && !state.opening,
                        wallpaperThrough = wallpaperThrough, onPanel = true)
                    // 模糊/精确真实切换：精确只留标题精确/前缀命中。
                    FilterChip(selected = matchMode == SearchMatchMode.EXACT,
                        onClick = { matchModeName = matchMode.toggled().name },
                        label = { Text(matchMode.label, maxLines = 1) },
                        modifier = Modifier.minimumInteractiveComponentSize().heightIn(min = 36.dp))
                }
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
                    state.loading -> "正在搜索 ${state.searched}/${state.total} 个来源 · 已找到 $totalItems 条 · ${visibleAggregated.size} 部"
                    state.cancelled -> "已取消，已有 $totalItems 条结果仍可点播"
                    else -> buildString {
                        append("已搜 ${state.searched}/${state.total} 个来源 · 共 $totalItems 条 · 合并为 ${visibleAggregated.size} 部")
                        if (summary.failed > 0) append(" · ${summary.failed} 个失败")
                        if (summary.empty > 0) append(" · ${summary.empty} 个无结果")
                    }
                }, Modifier.weight(1f)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (state.loading) TextButton(onClick = onCancel, modifier = Modifier.minimumInteractiveComponentSize().heightIn(min = 36.dp)) { Text("取消") }
                // 删冗余入口：已有结果时重试失败源/加载更多在页尾，顶栏不再重复摆重试。
                else if (visibleAggregated.isEmpty()) TextButton(onClick = onRetry, enabled = idle && state.keyword.isNotBlank(), modifier = Modifier.minimumInteractiveComponentSize().heightIn(min = 36.dp)) {
                    Text(if (state.cancelled) "重新搜索" else "重试")
                }
            }
            if (!idle) LinearProgressIndicator(
                progress = {
                    if (state.total > 0) (state.searched.toFloat() / state.total).coerceIn(0f, 1f)
                    else 0f
                },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)))
            // 工具行：排序横滑 + 三列/双列/列表小分段（默认三卡一行）；
            // 来源筛选在左侧搜索源竖栏，不再顶部横排 chips。
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LazyRow(Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    items(SearchAggregateSort.entries, key = { "sort:" + it.name }) { option ->
                        FilterChip(selected = sort == option,
                            onClick = { sortName = option.name },
                            label = { Text(option.label, maxLines = 1) },
                            modifier = Modifier.minimumInteractiveComponentSize().heightIn(min = 36.dp))
                    }
                }
                // 左栏隐藏（播放器内嵌窄窗）时过滤入口不能跟着消失：
                // 工具行补一枚过滤开关，与左栏「过滤」同一状态。
                if (!showRail) FilterChip(
                    selected = showFilter || filter.isNotBlank(),
                    onClick = { showFilter = !showFilter },
                    label = { Text("过滤", maxLines = 1) },
                    modifier = Modifier.minimumInteractiveComponentSize()
                        .heightIn(min = 36.dp))
                SearchLayoutSegmented(layout = layout, onLayoutChange = setLayout)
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

        Row(Modifier.fillMaxWidth().weight(1f)) {
            // 左侧搜索源竖栏（哥哥截图定稿）：过滤 + 全部总数 + 各源条数，
            // 三种视图都保留；独立搜索页恒显示，窄窗内嵌搜索才按宽度决定。
            if (showRail) {
                SearchSourceRail(
                    groups = searchRailGroups(state.groups, state.loading),
                    totalItems = totalItems,
                    selectedId = sourceFilterId,
                    filterActive = showFilter || filter.isNotBlank(),
                    onFilterToggle = { showFilter = !showFilter },
                    onSelect = { sourceFilterId = it },
                    panelColor = panel,
                )
                Box(Modifier.width(1.dp).fillMaxHeight()
                    .background(MaterialTheme.colorScheme.outlineVariant
                        .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border)))
            }
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // 右侧默认三卡一行，可切双列/列表行；宽窗网格再增一列。
            val effectiveColumns = searchEffectiveColumns(layout, maxWidth.value.toInt())
            // 有左栏时网格只垫页边距：整宽居中边距再叠进右栏会把
            // 三列整体右挤、左空右窄；无左栏才用居中边距。
            val gridSidePadding = if (showRail) dev.yingzhou.app.ui.YzSpace.page
                else sidePadding
            LazyVerticalGrid(columns = GridCells.Fixed(effectiveColumns), state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = gridSidePadding,
                    end = gridSidePadding, top = 8.dp,
                    bottom = 22.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
                horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
                verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap)) {
                if (state.loading && state.groups.isEmpty() && state.error == null) {
                    items(count = effectiveColumns * 2, key = { "search-skeleton:$it" },
                        contentType = { "search-skeleton:${layout.preference}" }) {
                        SearchSkeletonCard(layout)
                    }
                }
                // 最佳匹配整宽横卡置顶（相关度首条），其余进网格；多源徽标/集数在卡内。
                bestMatch?.let { hit ->
                    item(key = "agg-best:${hit.key}", span = { GridItemSpan(maxLineSpan) },
                        contentType = { "search-best" }) {
                        // 定稿预览 bestline 小条：绿点+最佳匹配片名+来源数，
                        // 不再整宽大卡；点条与点卡同链路（多源选源/单源直达）。
                        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(panel)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant
                                .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border),
                                RoundedCornerShape(12.dp))
                            .clickable(enabled = !state.opening) {
                                if (hit.variants.size > 1) picking = hit
                                else onOpen(hit.primary)
                            }
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(50))
                                .background(Color(0xFF35D07F)))
                            Text("最佳匹配", style = MaterialTheme.typography.labelMedium,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary, maxLines = 1)
                            Text(hit.primary.vod.vodName, Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (hit.sourceCount > 1) Text("${hit.sourceCount} 个来源",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(restHits, key = { "agg:${it.key}" },
                    contentType = { "search-agg:${layout.preference}" }) { hit ->
                    Box(Modifier.fillMaxHeight().animateItem(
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
                if (visibleAggregated.isEmpty() && !state.loading && state.error == null &&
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
                            filtering -> ({ filter = ""; sourceFilterId = null; showFilter = false; matchModeName = SearchMatchMode.FUZZY.name })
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
    }

    // 多源选源面板：每行一个来源的真实信息（集数/画质/备注），点行选该源直接播放。
    picking?.let { hit ->
        ModalBottomSheet(onDismissRequest = { picking = null }) {
            Column(Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp)
                .padding(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(hit.primary.vod.vodName, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("${hit.sourceCount} 个来源有这部 · 选一个直接播放",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                hit.variants.forEach { (source, result) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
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
                            dev.yingzhou.app.ui.YzMarqueeText(
                                searchSourceLabel(source).ifBlank { source.name },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                modifier = Modifier.fillMaxWidth())
                            val detail = listOf(
                                normalizeSearchRemarks(result.vod.vodRemarks),
                                searchMetaLine(result.vod),
                            ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                            if (detail.isNotBlank()) Text(detail, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        // 该来源全部徽章（评分/规格/产地/评级/集数），设置开关真生效。
                        // 徽章行限宽横滑：不限宽时它先量满整行，
                        // 源名列被挤到只剩几个字、箭头被顶出屏。
                        BadgeRow(dev.yingzhou.app.data.MediaBadges
                            .forVod(result.vod).map { it.label },
                            Modifier.widthIn(max = 148.dp))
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
        Text(title, style = MaterialTheme.typography.titleMedium,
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

/** 小徽标：委托共享 BadgeChip，样式/大小随徽章设置真生效。 */
@Composable
private fun SearchBadge(label: String, accent: Boolean = false) {
    BadgeChip(label, accent)
}

/** 源标签整行金胶囊跑马灯：长源名左右滚动看完整，不截断。 */
@Composable
private fun SourceLabelMarquee(label: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(modifier.clip(RoundedCornerShape(50))
        .background(dev.yingzhou.app.ui.yzLiquidGoldBrush(c))
        .padding(horizontal = 7.dp, vertical = 2.dp)) {
        dev.yingzhou.app.ui.YzMarqueeText(label,
            style = MaterialTheme.typography.labelSmall,
            color = c.onPrimary,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth())
    }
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
    val meta = remember(vod.vodYear, vod.vodArea, vod.typeName, vod.vodRemarks) {
        searchMetaLine(vod)
    }
    val sourceLabel = remember(hit.primarySource.groupName, hit.primarySource.name) {
        searchSourceLabel(hit.primarySource)
    }
    // 徽章全显：来源胶囊 + 各来源识别到的全部徽章并集（评分/分辨率/
    // HDR/编码/音频/字幕/产地/评级/集数），分组单枚开关与置顶真生效；
    // 备注原文不在徽章里时追加，不丢信息、不编造。
    val mediaBadges = dev.yingzhou.app.data.MediaBadges.union(
        hit.variants.map { dev.yingzhou.app.data.MediaBadges.forVod(it.second.vod) }
    ).map { it.label }
    val remarks = normalizeSearchRemarks(vod.vodRemarks)
    // 源标签单独整行跑马灯完整显示，不塞徽章行被卡宽截断。
    val badges = buildList {
        addAll(mediaBadges)
        if (remarks.isNotBlank() && remarks !in mediaBadges) add(remarks)
    }.distinct()
    val pressSource = remember { MutableInteractionSource() }
    Surface(onClick = onClick, enabled = enabled, interactionSource = pressSource,
        modifier = Modifier.fillMaxWidth()
            .then(if (layout == SearchResultLayout.LIST) Modifier else Modifier.fillMaxHeight())
            .heightIn(min = 48.dp)
            .yzPressScale(pressSource, .97f)
            .alpha(if (enabled) 1f else 0.55f)
            .semantics {
                contentDescription = listOf(vod.vodName, meta,
                    if (hit.sourceCount > 1) "${hit.sourceCount}个来源" else sourceLabel)
                    .filter { it.isNotBlank() }.joinToString("，")
            },
        shape = RoundedCornerShape(12.dp),
        color = panelColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 1.dp, shadowElevation = 3.dp) {
        if (layout == SearchResultLayout.CARDS || layout == SearchResultLayout.THREE) Column {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.fillMaxWidth(),
                emptyList())
            Text(vod.vodName, Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp),
                style = MaterialTheme.typography.bodySmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // meta 固定一行高：没年份/集数的卡也占位，三卡一行等高不参差。
            Text(meta.ifBlank { " " },
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 1.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 源行恒占一行：单源显源名、多源显来源数，三卡等高不参差，
            // 来源数也不再在徽章行重复一枚。
            SourceLabelMarquee(
                if (hit.sourceCount > 1) "${hit.sourceCount} 个来源 · 点选"
                else sourceLabel.ifBlank { "来源未知" },
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 3.dp))
            BadgeRow(badges,
                Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 3.dp, bottom = 6.dp),
                accentFirst = true, showEmptyPlaceholder = true)
        } else Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            MediaPoster(vod.vodPic, vod.vodName, Modifier.width(54.dp),
                emptyList())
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
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                SourceLabelMarquee(
                    if (hit.sourceCount > 1) "${hit.sourceCount} 个来源 · 点选"
                    else sourceLabel.ifBlank { "来源未知" },
                    Modifier.fillMaxWidth())
                BadgeRow(badges, accentFirst = true,
                    showEmptyPlaceholder = true)
            }
            if (hit.variants.size > 1) Icon(
                dev.yingzhou.app.ui.appGlyph("chevron"), null,
                Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 小分段（三列/双列/列表，默认三列）：34dp 高，选中主色填充。 */
@Composable
private fun SearchLayoutSegmented(
    layout: SearchResultLayout,
    onLayoutChange: (SearchResultLayout) -> Unit,
) {
    val options = listOf(
        SearchResultLayout.THREE to "三列",
        SearchResultLayout.CARDS to "双列",
        SearchResultLayout.LIST to "列表",
    )
    Row(Modifier.clip(RoundedCornerShape(12.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .72f))
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant
            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.border), RoundedCornerShape(12.dp))
        .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        options.forEach { (value, label) ->
            val active = value == layout
            Box(Modifier.minimumInteractiveComponentSize().heightIn(min = 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (active) MaterialTheme.colorScheme.primary
                    else Color.Transparent)
                .clickable { onLayoutChange(value) }
                .padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold
                        else androidx.compose.ui.text.font.FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1)
            }
        }
    }
}

/** 左侧搜索源竖栏：过滤、全部+总数、各源名+条数，选中态清楚，失败源标注。 */
@Composable
private fun SearchSourceRail(
    groups: List<dev.yingzhou.app.ui.player.SourceSearchGroup>,
    totalItems: Int,
    selectedId: String?,
    filterActive: Boolean,
    onFilterToggle: () -> Unit,
    onSelect: (String?) -> Unit,
    panelColor: Color,
) {
    LazyColumn(
        Modifier.width(SearchSourceRailSpec.RAIL_WIDTH_DP.dp).fillMaxHeight()
            .background(panelColor)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(key = "rail-filter") {
            SearchRailRow(label = "过滤", count = null, selected = filterActive,
                failed = false, loading = false, onClick = onFilterToggle)
        }
        item(key = "rail-all") {
            SearchRailRow(label = "全部", count = totalItems, selected = selectedId == null,
                failed = false, loading = false, onClick = { onSelect(null) })
        }
        items(groups, key = { "rail:" + it.source.id }) { group ->
            val failed = !group.loading && group.error != null && group.items.isEmpty()
            SearchRailRow(
                // 源名完整：接口名 · 站源名同卡片/选源面板口径，
                // 同名站源靠接口名区分，不只显站源名分不清。
                label = searchSourceLabel(group.source).ifBlank { "未命名源" },
                count = if (failed) null else group.items.size,
                selected = selectedId == group.source.id,
                failed = failed, loading = group.loading,
                onClick = { onSelect(group.source.id) },
            )
        }
    }
}

@Composable
private fun SearchRailRow(
    label: String,
    count: Int?,
    selected: Boolean,
    failed: Boolean,
    loading: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // 源名完整显示且只显一份：短名两行换行看全，长名整行跑马灯
        // 滚动看全（旧版两行截断文本+跑马灯同屏重复一份）。
        // 条数固定右侧不被挤压。
        val labelColor = when {
            failed -> MaterialTheme.colorScheme.error
            selected -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Box(Modifier.weight(1f)
            .semantics { contentDescription = label }) {
            if (label.length > 7) dev.yingzhou.app.ui.YzMarqueeText(
                label, style = MaterialTheme.typography.bodySmall,
                color = labelColor,
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold
                    else androidx.compose.ui.text.font.FontWeight.Normal,
                modifier = Modifier.fillMaxWidth())
            else Text(label, style = MaterialTheme.typography.bodySmall,
                fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold
                    else androidx.compose.ui.text.font.FontWeight.Normal,
                color = labelColor,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            loading -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            failed -> Text("失败", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error, maxLines = 1)
            count != null -> Text("$count", style = MaterialTheme.typography.labelSmall,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
