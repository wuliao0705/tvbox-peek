package dev.yingzhou.app.ui.home

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.CardDefaults
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PageSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.LoadState
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.ui.EmptyBlock
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion

/**
 * 相同字段组合在不同命名空间内独立计数。
 * 保留重复结果，避免直接拼接字段或使用哈希值产生 Lazy key 冲突。
 */
private fun <T> legacyHomeKeys(
    namespace: String,
    values: List<T>,
    identity: (T) -> String,
): List<String> {
    val occurrences = HashMap<String, Int>()
    return values.map { value ->
        val raw = identity(value)
        val occurrence = occurrences[raw] ?: 0
        occurrences[raw] = occurrence + 1
        "$namespace:${raw.length}:$raw:$occurrence"
    }
}

private fun legacyPosterKeys(values: List<Vod>): List<String> =
    legacyHomeKeys("poster", values) { vod ->
        val id = vod.vodId.toString()
        "${id.length}:$id:${vod.vodName}"
    }

private class LegacyGridMetrics(spec: HomeLayoutSpec, width: Dp) {
    private val detail = spec.detail
    private val inset = detail.n("pageInsetDp").dp
    val columnCount = spec.columnsForViewport(width.value)
    val columns = GridCells.Fixed(columnCount)
    val columnGap = detail.n("columnGapDp").dp
    val rowGap = detail.n("rowGapDp").dp
    val coverRatio = spec.coverAspectRatio
    val contentPadding = PaddingValues(
        start = inset,
        end = inset,
        top = 12.dp,
        bottom = 24.dp,
    )
}

/**
 * 一个数据长度只自动请求一次。
 * 页尾请求失败或返回空页时，保留用户手动续载能力。
 */
private class LegacyPageGate {
    var requested by mutableStateOf(false)
        private set

    private var lastRequestAt = -1L

    fun request(manual: Boolean, load: () -> Unit) {
        if (!manual && requested) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastRequestAt >= 0L && now - lastRequestAt < 600L) return
        lastRequestAt = now
        requested = true
        load()
    }
}

@Composable
private fun LegacyContinueLoading(
    gate: LegacyPageGate,
    onLoadMore: () -> Unit,
) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        dev.yingzhou.app.ui.YzTonalButton(
            label = "继续加载",
            onClick = { gate.request(manual = true, load = onLoadMore) },
            modifier = Modifier.widthIn(min = 168.dp),
        )
    }
}

@Composable
private fun LegacyHomeSkeleton(grid: LegacyGridMetrics) {
    val c = MaterialTheme.colorScheme
    val shape = NightSailCardShape
    val placeholder = c.surfaceVariant.copy(alpha = .58f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxHeight < 240.dp || maxWidth < 180.dp) {
            LoadingBlock("正在加载首页…")
        } else {
            LazyVerticalGrid(
                columns = grid.columns,
                contentPadding = grid.contentPadding,
                horizontalArrangement = Arrangement.spacedBy(grid.columnGap),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
            ) {
                item(
                    key = "skeleton:hero",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "skeleton-hero",
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .height(152.dp)
                            .clip(NightSailHeroShape)
                            .background(Brush.linearGradient(listOf(
                                c.primaryContainer.copy(alpha = .38f),
                                c.surfaceVariant.copy(alpha = .24f))))
                            .border(1.dp, Brush.linearGradient(listOf(
                                c.primary.copy(alpha = .30f),
                                c.outlineVariant.copy(alpha = .14f))), NightSailHeroShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoadingBlock("正在加载首页…")
                    }
                }
                item(
                    key = "skeleton:categories",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "skeleton-categories",
                ) {
                    Row(
                        Modifier.fillMaxWidth().clearAndSetSemantics { },
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        repeat(4) {
                            Box(
                                Modifier.weight(1f)
                                    .height(34.dp)
                                    .clip(NightSailCardShape)
                                    .background(placeholder),
                            )
                        }
                    }
                }
                items(
                    count = grid.columnCount * 2,
                    key = { "skeleton:poster:$it" },
                    contentType = { "skeleton-poster" },
                ) {
                    Column(
                        Modifier.fillMaxWidth().clearAndSetSemantics { },
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            Modifier.fillMaxWidth()
                                .aspectRatio(grid.coverRatio)
                                .clip(shape)
                                .background(placeholder),
                        )
                        Box(
                            Modifier.fillMaxWidth(.84f)
                                .height(13.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(placeholder),
                        )
                        Box(
                            Modifier.fillMaxWidth(.52f)
                                .height(10.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(placeholder.copy(alpha = .32f)),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LegacyHomeScreen(
    onOpenDetail: (Vod) -> Unit,
    onOpenSettings: () -> Unit,
    reloadKey: Int = 0,
    vm: HomeViewModel = viewModel(),
) {
    val home by vm.home.collectAsState()
    val page by vm.page.collectAsState()
    val mode by vm.mode.collectAsState()
    val keyword by vm.keyword.collectAsState()
    val sourceLabel by vm.sourceLabel.collectAsState()
    val filters by vm.filters.collectAsState()
    val selectedFilters by vm.selectedFilters.collectAsState()
    val loadingMore by vm.loadingMore.collectAsState()
    val hasMore by vm.hasMore.collectAsState()
    val focusManager = LocalFocusManager.current
    val layout = LocalHomeLayout.current
    var lastSubmitted by remember(vm) {
        mutableStateOf<Pair<String, Long>?>(null)
    }
    val submitSearch: () -> Unit = {
        val query = keyword.trim()
        val recent = lastSubmitted
        val now = android.os.SystemClock.elapsedRealtime()
        val duplicate = recent != null &&
            recent.first == query &&
            (now - recent.second < 600L ||
                (mode == HomeViewModel.Mode.SEARCH && page is LoadState.Loading))
        if (query.isNotEmpty() && !duplicate) {
            lastSubmitted = query to now
            focusManager.clearFocus()
            vm.search()
        }
    }
    val returnHome: () -> Unit = {
        focusManager.clearFocus()
        lastSubmitted = null
        vm.backToHome()
    }
    var sourcePicker by remember { mutableStateOf(false) }
    if (sourcePicker) HomeSourcePicker(
        onDismiss = { sourcePicker = false },
        onSelected = { sourcePicker = false; vm.refreshSourceLabel(); vm.loadHome(true) },
        onManage = { sourcePicker = false; onOpenSettings() },
    )

    LaunchedEffect(reloadKey) {
        vm.refreshSourceLabel()
        vm.loadHome(force = reloadKey > 0)
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column(Modifier.heightIn(min = 48.dp).clickable(
                            role = Role.Button,
                            onClickLabel = "切换接口或 Python 源",
                        ) {
                            focusManager.clearFocus()
                            sourcePicker = true
                        },
                            verticalArrangement = Arrangement.Center) {
                            Text("首页", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            if (sourceLabel.isNotBlank()) {
                                Text(
                                    sourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        // 切换入口只在标题处（点标题/源名），顶栏不再叠第二个切换键。
                        IconButton(onClick = onOpenSettings) {
                            dev.yingzhou.app.ui.SvgIcon("source", "管理接口与文件")
                        }
                    },
                )
                OutlinedTextField(
                    value = keyword,
                    onValueChange = vm::onKeywordChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("搜索片名") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                    leadingIcon = { dev.yingzhou.app.ui.SvgIcon("search", null) },
                    trailingIcon = {
                        if (keyword.isNotEmpty()) {
                            IconButton(onClick = {
                                vm.onKeywordChange("")
                                returnHome()
                            }) {
                                Icon(dev.yingzhou.app.ui.appGlyph("close"), contentDescription = "清空")
                            }
                        }
                    },
                    shape = NightSailCardShape,
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (mode != HomeViewModel.Mode.HOME) {
                        TextButton(onClick = returnHome, modifier = Modifier.heightIn(min = 48.dp)) { Text("返回首页") }
                    }
                    Spacer(Modifier.weight(1f))
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        label = "搜索",
                        onClick = submitSearch,
                        enabled = keyword.isNotBlank(),
                        icon = "search",
                        modifier = Modifier.widthIn(min = 132.dp),
                    )
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            val availableWidth = maxWidth
            val grid = remember(layout, availableWidth) {
                LegacyGridMetrics(layout, availableWidth)
            }
            when (mode) {
                HomeViewModel.Mode.HOME -> HomeBody(
                    state = home,
                    grid = grid,
                    onOpenDetail = onOpenDetail,
                    onOpenCategory = { c -> vm.openCategory(c.typeId, c.typeName, c.tag) },
                    onRetry = { vm.loadHome(true) },
                )
                // 文件夹点开即视频列表，与分类同走 CategoryBody（分页/筛选/重试语义一致）。
                HomeViewModel.Mode.CATEGORY, HomeViewModel.Mode.FOLDER -> CategoryBody(
                    state = page,
                    grid = grid,
                    filters = filters,
                    selectedFilters = selectedFilters,
                    loadingMore = loadingMore,
                    hasMore = hasMore,
                    onOpenDetail = onOpenDetail,
                    onFilterPick = vm::setFilter,
                    onClearFilters = vm::clearFilters,
                    onLoadMore = vm::loadMore,
                    onRetry = vm::refreshCurrent,
                )
                HomeViewModel.Mode.SEARCH -> SearchBody(
                    state = page,
                    grid = grid,
                    loadingMore = loadingMore,
                    hasMore = hasMore,
                    onOpenDetail = onOpenDetail,
                    onLoadMore = vm::searchMore,
                    onRetry = {
                        focusManager.clearFocus()
                        vm.search(force = true)
                    },
                )
            }
        }
    }
}

@Composable
private fun HomeBody(
    state: LoadState<HomeData>,
    grid: LegacyGridMetrics,
    onOpenDetail: (Vod) -> Unit,
    onOpenCategory: (dev.yingzhou.app.data.VodClass) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        is LoadState.Idle, is LoadState.Loading -> LegacyHomeSkeleton(grid)
        is LoadState.Failure -> ErrorBlock(state.message, state.detail, onRetry)
        is LoadState.Success<HomeData> -> {
            val data = state.data
            if (data.classes.isEmpty() && data.list.isEmpty()) {
                Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyBlock(
                            "这个数据源没有返回内容",
                            "检查 CMS API 地址或导入的 .py 源是否正确。",
                        )
                    }
                    TextButton(
                        onClick = onRetry,
                        modifier = Modifier.padding(bottom = 12.dp).heightIn(min = 48.dp),
                    ) {
                        Text("刷新首页")
                    }
                }
                return
            }
            val posterKeys = remember(data.list) { legacyPosterKeys(data.list) }
            val categoryKeys = remember(data.classes) {
                legacyHomeKeys("category", data.classes) { category ->
                    val id = category.typeId.toString()
                    "${id.length}:$id:${category.typeName}"
                }
            }
            LazyVerticalGrid(
                columns = grid.columns,
                contentPadding = grid.contentPadding,
                horizontalArrangement = Arrangement.spacedBy(grid.columnGap),
                verticalArrangement = Arrangement.spacedBy(grid.rowGap),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (data.list.isNotEmpty()) item(
                    key = "home:carousel",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "carousel",
                ) {
                    HomePosterCarousel(data.list, onOpenDetail)
                }
                if (data.classes.isNotEmpty()) {
                    item(
                        key = "home:categories",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "categories",
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(
                                data.classes,
                                key = { index, _ -> categoryKeys[index] },
                                contentType = { _, _ -> "category-chip" },
                            ) { _, c ->
                                dev.yingzhou.app.ui.YzChip(c.typeName.ifBlank { "未命名分类" }, selected = false,
                                    onClick = { onOpenCategory(c) })
                            }
                        }
                    }
                }
                if (data.list.isEmpty() && data.filters.values.all { it.isEmpty() }) {
                    item(
                        key = "home:missing-filters",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "recommendation-notice",
                    ) {
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(NightSailPanelShape)
                                .background(Brush.linearGradient(listOf(
                                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .78f),
                                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .52f))))
                                .border(1.dp, Brush.linearGradient(listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = .32f),
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = .14f))), NightSailPanelShape)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("源已返回一级分类，推荐与二级筛选暂未返回。可先进入分类，或刷新首页重试。",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("刷新分类与筛选") }
                        }
                    }
                }
                if (data.list.isEmpty() && data.filters.values.any { it.isNotEmpty() }) {
                    item(
                        key = "home:missing-recommendations",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "recommendation-notice",
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                "暂时没有推荐内容，可从上方分类浏览。",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("刷新首页")
                            }
                        }
                    }
                }
                itemsIndexed(data.list, key = { i, _ -> posterKeys[i] }, contentType = { _, _ -> "poster" }) { _, vod ->
                    Box(Modifier.animateItem()) { VodCard(vod, onClick = { onOpenDetail(vod) }) }
                }
            }
        }
    }
}

/** 分类页：筛选条 + 网格 + 加载更多。 */
@Composable
private fun CategoryBody(
    state: LoadState<dev.yingzhou.app.data.PageData>,
    grid: LegacyGridMetrics,
    filters: List<VodFilter>,
    selectedFilters: Map<String, String>,
    loadingMore: Boolean,
    hasMore: Boolean,
    onOpenDetail: (Vod) -> Unit,
    onFilterPick: (key: String, value: String) -> Unit,
    onClearFilters: () -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        if (filters.isNotEmpty()) {
            FilterBar(filters, selectedFilters, onFilterPick, onClearFilters)
        }
        when (state) {
        is LoadState.Idle, is LoadState.Loading -> LoadingBlock()
        is LoadState.Failure -> ErrorBlock(state.message, state.detail, onRetry)
        is LoadState.Success<dev.yingzhou.app.data.PageData> -> {
            val gridState = rememberLazyGridState()
            val pageSize = state.data.list.size
            val posterKeys = remember(state.data.list) { legacyPosterKeys(state.data.list) }
            val gate = remember(gridState, pageSize, selectedFilters) { LegacyPageGate() }
            // 距底约 12 条（约 4 行）提前预取下一页：旧版距底 4 条才触发，
            // 快滑到底必然等请求；gate 仍防重复触发。
            val shouldLoadMore by remember(gridState, pageSize) {
                derivedStateOf {
                    val layout = gridState.layoutInfo
                    val last = layout.visibleItemsInfo.lastOrNull()?.index
                        ?: return@derivedStateOf false
                    pageSize > 0 &&
                        layout.totalItemsCount >= pageSize &&
                        last >= (pageSize - 12).coerceAtLeast(0)
                }
            }
            LaunchedEffect(shouldLoadMore, hasMore, loadingMore, gate) {
                if (shouldLoadMore && hasMore && !loadingMore) {
                    gate.request(manual = false, load = onLoadMore)
                }
            }

            LazyVerticalGrid(
                columns = grid.columns,
                contentPadding = grid.contentPadding,
                horizontalArrangement = Arrangement.spacedBy(grid.columnGap),
                verticalArrangement = Arrangement.spacedBy(grid.rowGap),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
            ) {
                if (state.data.list.isEmpty()) {
                    item(
                        key = "category:empty",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "empty",
                    ) {
                        EmptyBlock("该分类暂时没有内容", state.data.diagnostic.ifBlank {
                            "上方二级筛选仍可切换，也可清除筛选后重试。"
                        }, actionLabel = if (selectedFilters.isNotEmpty()) "清除筛选" else "刷新重试",
                            onAction = if (selectedFilters.isNotEmpty()) onClearFilters else onRetry)
                    }
                }
                itemsIndexed(state.data.list, key = { i, _ -> posterKeys[i] }, contentType = { _, _ -> "poster" }) { _, vod ->
                    Box(Modifier.animateItem()) { VodCard(vod, onClick = { onOpenDetail(vod) }) }
                }
                if (loadingMore) {
                    item(
                        key = "category:loading",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "loading-more",
                    ) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { dev.yingzhou.app.ui.YzLoadingSpinner(size = 24.dp) }
                    }
                } else if (!hasMore) {
                    item(
                        key = "category:end",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "end",
                    ) {
                        Text(
                            "没有更多了",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                } else if (gate.requested || pageSize == 0) {
                    item(
                        key = "category:continue",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "continue",
                    ) {
                        LegacyContinueLoading(gate, onLoadMore)
                    }
                }
            }
        }
    }
    }
}

/** 搜索页：网格 + 分页加载更多 + 空态。 */
@Composable
private fun SearchBody(
    state: LoadState<dev.yingzhou.app.data.PageData>,
    grid: LegacyGridMetrics,
    loadingMore: Boolean,
    hasMore: Boolean,
    onOpenDetail: (Vod) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        is LoadState.Idle, is LoadState.Loading -> LoadingBlock("正在搜索…")
        is LoadState.Failure -> ErrorBlock(state.message, state.detail, onRetry)
        is LoadState.Success<dev.yingzhou.app.data.PageData> -> {
            if (state.data.list.isEmpty()) {
                EmptyBlock("没有找到内容", "换个关键词再试，或原样重新搜索。",
                    actionLabel = "重新搜索", onAction = onRetry)
                return
            }
            val gridState = rememberLazyGridState()
            val pageSize = state.data.list.size
            val posterKeys = remember(state.data.list) { legacyPosterKeys(state.data.list) }
            val gate = remember(gridState, pageSize) { LegacyPageGate() }
            val shouldLoadMore by remember(gridState, pageSize) {
                derivedStateOf {
                    val layout = gridState.layoutInfo
                    val last = layout.visibleItemsInfo.lastOrNull()?.index
                        ?: return@derivedStateOf false
                    pageSize > 0 &&
                        layout.totalItemsCount >= pageSize &&
                        last >= (pageSize - 12).coerceAtLeast(0)
                }
            }
            LaunchedEffect(shouldLoadMore, hasMore, loadingMore, gate) {
                if (shouldLoadMore && hasMore && !loadingMore) {
                    gate.request(manual = false, load = onLoadMore)
                }
            }
            LazyVerticalGrid(
                columns = grid.columns,
                contentPadding = grid.contentPadding,
                horizontalArrangement = Arrangement.spacedBy(grid.columnGap),
                verticalArrangement = Arrangement.spacedBy(grid.rowGap),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
            ) {
                itemsIndexed(state.data.list, key = { i, _ -> posterKeys[i] }, contentType = { _, _ -> "poster" }) { _, vod ->
                    Box(Modifier.animateItem()) { VodCard(vod, onClick = { onOpenDetail(vod) }) }
                }
                if (loadingMore) {
                    item(
                        key = "search:loading",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "loading-more",
                    ) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { dev.yingzhou.app.ui.YzLoadingSpinner(size = 24.dp) }
                    }
                } else if (!hasMore) {
                    item(
                        key = "search:end",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "end",
                    ) {
                        Text(
                            "没有更多了",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                } else if (gate.requested) {
                    item(
                        key = "search:continue",
                        span = { GridItemSpan(maxLineSpan) },
                        contentType = "continue",
                    ) {
                        LegacyContinueLoading(gate, onLoadMore)
                    }
                }
            }
        }
    }
}

/** Inline secondary dimensions stay visible and never cover the source toolbar. */
@Composable
private fun FilterBar(
    filters: List<VodFilter>,
    selectedFilters: Map<String, String>,
    onFilterPick: (key: String, value: String) -> Unit,
    onClearFilters: () -> Unit,
) {
    val filterKeys = remember(filters) {
        legacyHomeKeys("legacy-filter", filters) { it.key }
    }
    var expanded by remember(filterKeys) { mutableStateOf(false) }
    // 筛选展开高度动画走令牌（medium1）；系统关动画时直接落位不形变。
    Column(Modifier.fillMaxWidth().animateContentSize(
            if (rememberYzReducedMotion()) snap()
            else YzMotion.enter(YzMotion.medium1))
        .padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(dev.yingzhou.app.ui.appGlyph("settings"), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text("筛选", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (selectedFilters.isNotEmpty()) TextButton(
                onClick = onClearFilters,
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("重置") }
            TextButton(
                onClick = { expanded = !expanded },
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (expanded) "收起" else "全部 ${filters.size} 项")
                Icon(if (expanded) dev.yingzhou.app.ui.appGlyph("collapse") else dev.yingzhou.app.ui.appGlyph("expand"), null)
            }
        }
        if (expanded) {
            Column(Modifier.heightIn(max = 248.dp).verticalScroll(rememberScrollState())) {
                filters.forEach { f ->
                    val optionKeys = remember(f.values) {
                        legacyHomeKeys("legacy-option", f.values) { it.value }
                    }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name.ifBlank { f.key }, modifier = Modifier.width(54.dp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (f.values.none { it.value.isEmpty() }) item(
                                key = "legacy:all",
                                contentType = "all-option",
                            ) {
                                dev.yingzhou.app.ui.YzChip(
                                    dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(
                                        "全部", selectedFilters[f.key].isNullOrEmpty()),
                                    selected = selectedFilters[f.key].isNullOrEmpty(),
                                    onClick = {
                                        if (!selectedFilters[f.key].isNullOrEmpty()) {
                                            onFilterPick(f.key, "")
                                        }
                                    })
                            }
                            itemsIndexed(
                                f.values,
                                key = { i, _ -> optionKeys[i] },
                                contentType = { _, _ -> "filter-option" },
                            ) { _, option ->
                                val current = selectedFilters[f.key].orEmpty()
                                dev.yingzhou.app.ui.YzChip(
                                    dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(
                                        option.name.ifBlank { option.value.ifBlank { "全部" } },
                                        (selectedFilters[f.key] ?: "") == option.value),
                                    selected = (selectedFilters[f.key] ?: "") == option.value,
                                    onClick = {
                                        if (current != option.value) onFilterPick(f.key, option.value)
                                    })
                            }
                        }
                    }
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(
                    filters,
                    key = { i, _ -> filterKeys[i] },
                    contentType = { _, _ -> "filter-dropdown" },
                ) { _, f ->
                    FilterDropdown(f, selectedFilters[f.key]) { onFilterPick(f.key, it) }
                }
            }
        }
    }
}

@Composable
private fun FilterDropdown(
    filter: VodFilter,
    selectedValue: String?,
    onPick: (String) -> Unit,
) {
    var expanded by remember(filter.key) { mutableStateOf(false) }
    Box {
        val label = if (selectedValue.isNullOrBlank()) {
            filter.name.ifBlank { filter.key }
        } else {
            filter.values.firstOrNull { it.value == selectedValue }
                ?.name?.takeIf { it.isNotBlank() } ?: selectedValue
        }
        dev.yingzhou.app.ui.YzChip(
            dev.yingzhou.app.ui.medialist.InnerPageRules
                .selectedLabel(label, !selectedValue.isNullOrBlank()),
            selected = !selectedValue.isNullOrBlank(),
            onClick = { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (filter.values.none { it.value.isBlank() }) {
                DropdownMenuItem(
                    text = { Text(dev.yingzhou.app.ui.medialist.InnerPageRules
                        .selectedLabel("全部", selectedValue.isNullOrEmpty())) },
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        selected = selectedValue.isNullOrEmpty()
                    },
                    onClick = {
                        expanded = false
                        if (!selectedValue.isNullOrEmpty()) onPick("")
                    },
                )
            }
            filter.values.forEach { opt ->
                val current = opt.value == selectedValue.orEmpty()
                DropdownMenuItem(
                    text = {
                        Text(
                            dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(
                                opt.name.ifBlank { opt.value.ifBlank { "全部" } }, current),
                            maxLines = 1,
                            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (current) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp).semantics {
                        selected = current
                    },
                    onClick = {
                        expanded = false
                        if (!current) onPick(opt.value)
                    },
                )
            }
        }
    }
}

@Composable
fun VodCard(vod: Vod, onClick: () -> Unit, modifier: Modifier = Modifier) {
    HomeThemeVodCard(vod, onClick, modifier)
}
