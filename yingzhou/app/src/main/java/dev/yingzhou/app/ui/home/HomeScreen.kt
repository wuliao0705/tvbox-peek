package dev.yingzhou.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
                        Column(Modifier.heightIn(min = 48.dp).clickable { sourcePicker = true },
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
                        IconButton(onClick = { sourcePicker = true }) {
                            dev.yingzhou.app.ui.SvgIcon("switch", "切换接口或 Python 源")
                        }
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
                    keyboardActions = KeyboardActions(onSearch = { vm.search() }),
                    leadingIcon = { dev.yingzhou.app.ui.SvgIcon("search", null) },
                    trailingIcon = {
                        if (keyword.isNotEmpty()) {
                            IconButton(onClick = { vm.onKeywordChange(""); vm.backToHome() }) {
                                Icon(dev.yingzhou.app.ui.appGlyph("close"), contentDescription = "清空")
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                        unfocusedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                        focusedBorderColor = MaterialTheme.colorScheme.outlineVariant),
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    FilledTonalButton(onClick = { vm.search() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("搜索") }
                    if (mode != HomeViewModel.Mode.HOME) {
                        TextButton(onClick = vm::backToHome, modifier = Modifier.heightIn(min = 48.dp)) { Text("返回首页") }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (mode) {
                HomeViewModel.Mode.HOME -> HomeBody(
                    state = home,
                    onOpenDetail = onOpenDetail,
                    onOpenCategory = { c -> vm.openCategory(c.typeId, c.typeName) },
                    onRetry = { vm.loadHome(true) },
                )
                HomeViewModel.Mode.CATEGORY -> CategoryBody(
                    state = page,
                    filters = filters,
                    selectedFilters = selectedFilters,
                    loadingMore = loadingMore,
                    hasMore = hasMore,
                    onOpenDetail = onOpenDetail,
                    onFilterPick = vm::setFilter,
                    onClearFilters = vm::clearFilters,
                    onLoadMore = vm::loadMore,
                    onRetry = vm::retryCategory,
                )
                HomeViewModel.Mode.SEARCH -> SearchBody(
                    state = page,
                    loadingMore = loadingMore,
                    hasMore = hasMore,
                    onOpenDetail = onOpenDetail,
                    onLoadMore = vm::searchMore,
                    onRetry = { vm.search() },
                )
            }
        }
    }
}

@Composable
private fun HomeBody(
    state: LoadState<HomeData>,
    onOpenDetail: (Vod) -> Unit,
    onOpenCategory: (dev.yingzhou.app.data.VodClass) -> Unit,
    onRetry: () -> Unit,
) {
    when (state) {
        is LoadState.Idle, is LoadState.Loading -> LoadingBlock("正在加载首页…")
        is LoadState.Failure -> ErrorBlock(state.message, state.detail, onRetry)
        is LoadState.Success<HomeData> -> {
            val data = state.data
            if (data.classes.isEmpty() && data.list.isEmpty()) {
                EmptyBlock(
                    "这个数据源没有返回内容",
                    "检查 CMS API 地址或导入的 .py 源是否正确。",
                )
                return
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (data.list.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    HomePosterCarousel(data.list, onOpenDetail)
                }
                if (data.classes.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(data.classes, key = { it.typeId + "|" + it.typeName }) { c ->
                                dev.yingzhou.app.ui.YzChip(c.typeName, selected = false,
                                    onClick = { onOpenCategory(c) })
                            }
                        }
                    }
                }
                if (data.list.isEmpty() && data.filters.values.all { it.isEmpty() }) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Text("源已返回一级分类，推荐与二级筛选暂未返回。可先进入分类，或刷新首页重试。",
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = onRetry) { Text("刷新分类与筛选") }
                        }
                    }
                }
                items(data.list, key = { it.vodId + it.vodName }, contentType = { "poster" }) { vod ->
                    VodCard(vod, onClick = { onOpenDetail(vod) })
                }
            }
        }
    }
}

/** 分类页：筛选条 + 网格 + 加载更多。 */
@Composable
private fun CategoryBody(
    state: LoadState<dev.yingzhou.app.data.PageData>,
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
            // 滚动到底部自动触发加载更多
            val shouldLoadMore by remember {
                derivedStateOf {
                    val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    last >= gridState.layoutInfo.totalItemsCount - 4
                }
            }
            LaunchedEffect(shouldLoadMore, hasMore, loadingMore) {
                if (shouldLoadMore && hasMore && !loadingMore) onLoadMore()
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
            ) {
                if (state.data.list.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyBlock("该分类暂时没有内容", state.data.diagnostic.ifBlank {
                            "上方二级筛选仍可切换，也可清除筛选后重试。"
                        })
                    }
                }
                items(state.data.list, key = { it.vodId + it.vodName }, contentType = { "poster" }) { vod ->
                    VodCard(vod, onClick = { onOpenDetail(vod) })
                }
                if (loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator(Modifier.height(24.dp)) }
                    }
                } else if (!hasMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "没有更多了",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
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
                EmptyBlock("没有找到内容", "换个关键词再试。")
                return
            }
            val gridState = rememberLazyGridState()
            val shouldLoadMore by remember {
                derivedStateOf {
                    val last = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    last >= gridState.layoutInfo.totalItemsCount - 4
                }
            }
            LaunchedEffect(shouldLoadMore, hasMore, loadingMore) {
                if (shouldLoadMore && hasMore && !loadingMore) onLoadMore()
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 108.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
                state = gridState,
            ) {
                items(state.data.list, key = { it.vodId + it.vodName }, contentType = { "poster" }) { vod ->
                    VodCard(vod, onClick = { onOpenDetail(vod) })
                }
                if (loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator(Modifier.height(24.dp)) }
                    }
                } else if (!hasMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "没有更多了",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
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
    var expanded by remember(filters.map { it.key }) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().animateContentSize()
        .padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(dev.yingzhou.app.ui.appGlyph("settings"), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text("筛选", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (selectedFilters.isNotEmpty()) TextButton(onClick = onClearFilters) { Text("重置") }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起" else "全部 ${filters.size} 项")
                Icon(if (expanded) dev.yingzhou.app.ui.appGlyph("collapse") else dev.yingzhou.app.ui.appGlyph("expand"), null)
            }
        }
        if (expanded) {
            Column(Modifier.heightIn(max = 248.dp).verticalScroll(rememberScrollState())) {
                filters.forEach { f ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(f.name, modifier = Modifier.width(54.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (f.values.none { it.value.isEmpty() }) item {
                                dev.yingzhou.app.ui.YzChip("全部",
                                    selected = selectedFilters[f.key].isNullOrEmpty(),
                                    onClick = { onFilterPick(f.key, "") })
                            }
                            items(f.values, key = { it.value }) { option ->
                                dev.yingzhou.app.ui.YzChip(option.name,
                                    selected = (selectedFilters[f.key] ?: "") == option.value,
                                    onClick = { onFilterPick(f.key, option.value) })
                            }
                        }
                    }
                }
            }
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters, key = { it.key }) { f ->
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
    var expanded by remember { mutableStateOf(false) }
    Box {
        val label = if (selectedValue.isNullOrBlank()) {
            filter.name
        } else {
            filter.values.firstOrNull { it.value == selectedValue }?.name ?: selectedValue
        }
        dev.yingzhou.app.ui.YzChip(label, selected = !selectedValue.isNullOrBlank(),
            onClick = { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (filter.values.none { it.value.isBlank() }) {
                DropdownMenuItem(
                    text = { Text("全部") },
                    onClick = { expanded = false; onPick("") },
                )
            }
            filter.values.forEach { opt ->
                DropdownMenuItem(
                    text = { Text(opt.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        expanded = false
                        onPick(opt.value)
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
