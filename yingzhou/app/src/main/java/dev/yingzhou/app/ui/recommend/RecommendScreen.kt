package dev.yingzhou.app.ui.recommend

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import dev.yingzhou.app.recommendation.*
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.home.NightIndexBadge
import dev.yingzhou.app.ui.home.NightSailCardShape
import dev.yingzhou.app.ui.home.NightSailHeroShape
import dev.yingzhou.app.ui.home.NightSailKeyShape
import dev.yingzhou.app.ui.home.NightShelfHeader
import dev.yingzhou.app.ui.home.NightWake
import dev.yingzhou.app.ui.home.nightIndexText
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecommendScreen(
    onPlay: (dev.yingzhou.app.ui.player.SourceSearchResult) -> Unit,
    onBack: (() -> Unit)? = null,
    vm: RecommendViewModel = rememberRecommendViewModel(),
) {
    val state by vm.state.collectAsState()
    val query = state.query
    var showSettings by remember { mutableStateOf(false) }
    val list = rememberLazyListState()

    LaunchedEffect(vm) { vm.load() }

    var previousSubmittedQuery by remember { mutableStateOf(state.submittedQuery) }
    LaunchedEffect(state.submittedQuery) {
        if (previousSubmittedQuery != state.submittedQuery) {
            list.scrollToItem(0)
            previousSubmittedQuery = state.submittedQuery
        }
    }

    val searchCount = state.search.size
    val searchHasMore = state.searchHasMore
    val nearSearchEnd by remember(list, searchCount, searchHasMore) {
        derivedStateOf {
            if (!searchHasMore || searchCount == 0) {
                false
            } else {
                val last = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                last >= searchCount - 5
            }
        }
    }
    LaunchedEffect(list, state.submittedQuery, searchCount, searchHasMore) {
        if (state.submittedQuery.isBlank() || !searchHasMore || searchCount == 0) return@LaunchedEffect
        snapshotFlow { nearSearchEnd }
            .distinctUntilChanged()
            .collect { nearEnd ->
                if (nearEnd) vm.loadMoreSearch()
            }
    }

    DisposableEffect(vm) {
        onDispose {
            vm.cancelPlaybackSearch()
        }
    }

    val detail = state.selected
    BackHandler(enabled = detail != null && !showSettings) {
        vm.closeDetail()
    }

    val shelfContext = LocalContext.current
    val shelfStore = remember(shelfContext) {
        dev.yingzhou.app.convenience.SectionEditStore(shelfContext)
    }

    val presentShelves = remember(state.shelves) {
        state.shelves
            .filter {
                it.items.isNotEmpty() || it.error.isNotBlank() || it.calendarDay > 0
            }
            .distinctBy { shelfStableKey(it) }
            .map { shelf ->
                shelf.copy(items = shelf.items.distinctBy { it.key.ifBlank { it.title } })
            }
    }
    val presentTitles = remember(presentShelves) {
        presentShelves.map { it.title }.filter { it.isNotBlank() }.distinct()
    }

    LaunchedEffect(presentTitles) {
        if (presentTitles.isNotEmpty()) {
            shelfStore.noteSeen(
                dev.yingzhou.app.convenience.SectionCatalogs.PAGE_RECOMMEND,
                presentTitles,
            )
        }
    }

    val shelfOrder = remember(presentTitles) {
        shelfStore
            .read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_RECOMMEND)
            .applyDynamic(presentTitles)
    }
    val orderedShelves = remember(presentShelves, shelfOrder) {
        val byTitle = presentShelves.associateBy { it.title }
        shelfOrder.mapNotNull { byTitle[it] }
    }

    if (detail != null) {
        RecommendDetailScreen(
            detail,
            state.detail,
            state.detailLoading,
            state.playback,
            state.playbackLoading,
            state.playbackError,
            state.selectedSeason,
            state.seasonLoading,
            vm::loadSeason,
            onCancel = vm::cancelPlaybackSearch,
            onBack = vm::closeDetail,
            onFind = { vm.findPlayback(detail) },
            onPlay = { result ->
                vm.play(result)
                vm.takePlayback()?.let(onPlay)
            },
            state = state,
            vm = vm,
        )
    } else {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                dev.yingzhou.app.ui.YzPageHeader(
                    "榜单墙",
                    "豆瓣 / TMDB 榜单与资料",
                    Modifier.statusBarsPadding(),
                ) {
                    if (onBack != null) dev.yingzhou.app.ui.YzIconButton(
                        "arrow",
                        "返回搜索",
                        onBack,
                    )
                    dev.yingzhou.app.ui.YzIconButton(
                        "globe",
                        "影视资料设置",
                        { showSettings = true },
                    )
                }
            },
        ) { padding ->
            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                state = list,
                contentPadding = PaddingValues(
                    start = dev.yingzhou.app.ui.YzSpace.page,
                    end = dev.yingzhou.app.ui.YzSpace.page,
                    top = 4.dp,
                    bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current,
                ),
                verticalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.sectionGap - 6.dp),
            ) {
                item(key = "search") {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { vm.onQueryChange(it) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 62.dp),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    "搜索电影、剧集、动漫…",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    dev.yingzhou.app.ui.appGlyph("search"),
                                    "搜索",
                                )
                            },
                            trailingIcon = {
                                if (query.isNotEmpty()) {
                                    IconButton(
                                        onClick = { vm.clearSearch() },
                                        modifier = Modifier.size(48.dp),
                                    ) {
                                        Icon(
                                            dev.yingzhou.app.ui.appGlyph("close"),
                                            "清除搜索",
                                        )
                                    }
                                }
                            },
                            shape = NightSailCardShape,
                            keyboardOptions = KeyboardOptions(
                                imeAction = ImeAction.Search,
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = { vm.submitSearch() },
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                    alpha = .62f,
                                ),
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                                    alpha = .78f,
                                ),
                                unfocusedBorderColor = Color.Transparent,
                                focusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                        )
                        // 搜索主行动右置加高加宽，落拇指热区；船头形与首页搜索胶囊同形。
                        Button(
                            onClick = { vm.submitSearch() },
                            enabled = query.isNotBlank() && !state.searching,
                            shape = NightSailKeyShape,
                            modifier = Modifier.heightIn(min = 62.dp),
                            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                        ) {
                            Text(if (state.searching) "搜索中" else "搜索", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (state.searching) {
                        LinearProgressIndicator(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                        )
                    }

                    if (
                        state.submittedQuery.isNotBlank() &&
                        !state.searching &&
                        state.search.isEmpty()
                    ) {
                        InlineEmptyState(
                            "没有找到匹配影视",
                            "换个片名或只输入关键词试试。",
                            icon = dev.yingzhou.app.ui.appGlyph("search"),
                            modifier = Modifier.padding(top = 12.dp),
                            actionLabel = "清除搜索",
                            onAction = { vm.clearSearch() },
                        )
                    }

                    if (state.searchError.isNotBlank() && !state.searching) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = .72f),
                            shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    dev.yingzhou.app.ui.appGlyph("alert"),
                                    "搜索状态",
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    state.searchError,
                                    Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = { vm.submitSearch() },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("重试")
                                }
                            }
                        }
                    }

                    if (
                        state.submittedQuery.isBlank() &&
                        state.error.isNotBlank() &&
                        presentShelves.none { it.items.isNotEmpty() }
                    ) {
                        InlineEmptyState(
                            "榜单加载失败",
                            state.error,
                            icon = dev.yingzhou.app.ui.appGlyph("alert"),
                            modifier = Modifier.padding(top = 12.dp),
                            actionLabel = "重试",
                            onAction = { vm.load(true) },
                        )
                    }

                    if (state.submittedQuery.isBlank() && state.loading) {
                        LinearProgressIndicator(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                        )
                    }
                }

                if (
                    state.submittedQuery.isBlank() &&
                    state.loading &&
                    presentShelves.isEmpty()
                ) {
                    item(key = "recommend-skeleton") {
                        DiscoverShelfSkeleton()
                    }
                }

                if (
                    state.submittedQuery.isBlank() &&
                    !state.loading &&
                    state.error.isBlank() &&
                    presentShelves.isEmpty()
                ) {
                    item(key = "recommend-empty") {
                        InlineEmptyState(
                            "暂无榜单内容",
                            "可以先刷新榜单，或在影视资料设置中检查 TMDB 配置。",
                            icon = dev.yingzhou.app.ui.appGlyph("info"),
                            actionLabel = "刷新榜单",
                            onAction = { vm.load(true) },
                        )
                    }
                }

                if (state.submittedQuery.isBlank()) {
                    item(key = "hero") {
                        state.shelves
                            .firstOrNull { it.items.isNotEmpty() }
                            ?.items
                            ?.firstOrNull()
                            ?.let { HeroCard(it) { vm.open(it) } }
                    }
                }

                if (state.submittedQuery.isNotBlank()) {
                    itemsIndexed(
                        items = state.search,
                        key = { _, it -> "search:${it.key.ifBlank { it.title }}" },
                        contentType = { _, _ -> "title-row" },
                    ) { index, item ->
                        TitleRow(item, index) { vm.open(item) }
                    }

                    if (state.searchHasMore || state.searchLoadingMore) {
                        item(key = "search-more") {
                            // 「更多」整宽大键落列表尾拇指区，不再是弱文字钮。
                            dev.yingzhou.app.ui.YzTonalButton(
                                label = if (state.searchLoadingMore) "加载中…" else "加载更多结果",
                                onClick = { vm.loadMoreSearch() },
                                enabled = !state.searchLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                if (state.submittedQuery.isBlank()) {
                    orderedShelves.forEachIndexed { shelfIndex, shelf ->
                        item(key = "shelf:${shelfStableKey(shelf)}") {
                            // 夜航货架头：编号+大字标题+水痕，条数作副题。
                            NightShelfHeader(
                                index = shelfIndex,
                                title = shelf.title.ifBlank { "未命名货架" },
                                meta = "${shelf.items.size} 条",
                            )
                            if (shelf.error.isNotBlank()) {
                                Text(
                                    shelf.error,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }

                            if (shelf.items.isEmpty()) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                        .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
                                        .padding(horizontal = 12.dp, vertical = 12.dp)
                                        .heightIn(min = 48.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        dev.yingzhou.app.ui.appGlyph(
                                            if (shelf.error.isNotBlank()) "alert" else "info",
                                        ),
                                        "货架状态",
                                        tint = if (shelf.error.isNotBlank()) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                    Text(
                                        shelf.error.ifBlank { "暂无可展示内容" },
                                        Modifier.padding(start = 8.dp),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            // 海报大小错落：首张放大领航，其余奇偶下沉错位。
                            LazyRow(
                                Modifier.padding(top = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(dev.yingzhou.app.ui.YzSpace.cardGap),
                            ) {
                                itemsIndexed(
                                    items = shelf.items,
                                    key = { _, it -> "shelf-item:${it.key.ifBlank { it.title }}" },
                                    contentType = { _, _ -> "shelf-card" },
                                ) { itemIndex, title ->
                                    val stagger = Modifier.padding(
                                        top = when { itemIndex == 0 -> 0.dp; itemIndex % 2 == 0 -> 14.dp; else -> 6.dp },
                                    )
                                    if (state.tmdbStyle == TmdbStyle.STYLE2) {
                                        WideTitleCard(title, itemIndex, stagger) { vm.open(title) }
                                    } else {
                                        PosterCard(
                                            title,
                                            stagger.width(if (itemIndex == 0) 134.dp else 112.dp),
                                            index = itemIndex,
                                        ) { vm.open(title) }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "refresh-recommend") {
                        // 刷新落页尾整宽大键（拇指区），与「加载更多」同形。
                        dev.yingzhou.app.ui.YzTonalButton(
                            label = if (state.refreshing) "正在更新…" else "刷新榜单",
                            onClick = { vm.load(true) },
                            enabled = !state.refreshing,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (showSettings) {
        ModalBottomSheet(
            onDismissRequest = { showSettings = false },
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 720.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "影视资料与 TMDB",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { showSettings = false },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("完成")
                    }
                }
                dev.yingzhou.app.ui.settings.TmdbSettingsSection(
                    onSaved = { vm.applyConfig(it) },
                )
                Text(
                    "片源使用现有播放器打开，并保留原接口与线路。",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun HeroCard(
    title: DiscoverTitle,
    click: () -> Unit,
) {
    val label = title.title.ifBlank { "未命名影视" }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 300.dp)
            .height(300.dp)
            .shadow(12.dp, NightSailHeroShape)
            .clip(NightSailHeroShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开详情",
                onClick = click,
            )
            .semantics { contentDescription = "$label，打开详情" },
    ) {
        val image = title.backdrop.ifBlank { title.poster }
        if (image.isNotBlank()) {
            AsyncImage(
                image,
                label,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                label.take(2),
                Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .26f),
                        .34f to Color.Transparent,
                        .62f to Color.Transparent,
                        .84f to Color.Black.copy(alpha = .58f),
                        1f to Color.Black.copy(alpha = .88f),
                    ),
                ),
        )
        // 编号索引幽灵大字右上 + 水痕，与首页主视觉同口径。
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 18.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                nightIndexText(0),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White.copy(alpha = .55f),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
            )
            NightWake(Modifier.width(46.dp).height(9.dp), color = Color.White)
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                "今日首选 · NIGHT SAIL",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = .85f),
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                maxLines = 1,
            )
            Text(
                label,
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                discoverDisplayRating(title.rating)
                    .takeIf { it.isNotBlank() }
                    ?.let { rating ->
                        dev.yingzhou.app.ui.YzRating(rating, tint = Color.White)
                    }
                Text(
                    listOf(
                        discoverDisplayYear(title.year),
                        title.kind.name,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(.84f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.weight(1f))
                // 主行动右下拇指区：船头胶囊「查看详情」，与整卡点击同一回调。
                Box(
                    Modifier.heightIn(min = 48.dp)
                        .clip(NightSailKeyShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(role = Role.Button, onClick = click)
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "查看详情",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun PosterCard(
    title: DiscoverTitle,
    modifier: Modifier = Modifier,
    index: Int = -1,
    click: () -> Unit,
) {
    val label = title.title.ifBlank { "未命名影视" }
    Column(
        modifier
            .heightIn(min = 48.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开详情",
                onClick = click,
            )
            .semantics { contentDescription = "$label，打开详情" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .shadow(6.dp, NightSailCardShape)
                .clip(NightSailCardShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.take(2),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (title.poster.isNotBlank()) {
                AsyncImage(
                    title.poster,
                    label,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = .34f),
                            ),
                        ),
                    ),
            )
            if (index >= 0) {
                NightIndexBadge(index, Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            discoverDisplayRating(title.rating)
                .takeIf { it.isNotBlank() }
                ?.let { rating ->
                    Box(
                        Modifier
                            .align(if (index >= 0) Alignment.TopEnd else Alignment.TopStart)
                            .padding(6.dp)
                            .background(
                                Color.Black.copy(.58f),
                                RoundedCornerShape(6.dp),
                            )
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    ) {
                        dev.yingzhou.app.ui.YzRating(rating, tint = Color.White)
                    }
                }
            if (title.kind.name.isNotBlank()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .background(
                            Color.Black.copy(.55f),
                            RoundedCornerShape(5.dp),
                        )
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        title.kind.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (title.year.isNotBlank()) {
            Text(
                discoverDisplayYear(title.year),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** 样式二：横版大图卡（backdrop 优先，无大图回落海报），标题/评分压图底。 */
@Composable
private fun WideTitleCard(
    title: DiscoverTitle,
    index: Int = -1,
    modifier: Modifier = Modifier,
    click: () -> Unit,
) {
    val label = title.title.ifBlank { "未命名影视" }
    Box(
        modifier
            .width(if (index == 0) 272.dp else 244.dp)
            .aspectRatio(16f / 9f)
            .shadow(8.dp, NightSailCardShape)
            .clip(NightSailCardShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开详情",
                onClick = click,
            )
            .semantics { contentDescription = "$label，打开详情" },
    ) {
        val image = title.backdrop.ifBlank { title.poster }
        if (image.isNotBlank()) {
            AsyncImage(
                image,
                label,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                label.take(2),
                Modifier.align(Alignment.Center),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .18f),
                        .38f to Color.Transparent,
                        .78f to Color.Black.copy(alpha = .52f),
                        1f to Color.Black.copy(alpha = .84f),
                    ),
                ),
        )
        if (index >= 0) {
            NightIndexBadge(index, Modifier.align(Alignment.TopStart).padding(8.dp))
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                discoverDisplayRating(title.rating)
                    .takeIf { it.isNotBlank() }
                    ?.let { rating ->
                        dev.yingzhou.app.ui.YzRating(rating, tint = Color.White)
                    }
                if (title.year.isNotBlank()) {
                    Text(
                        discoverDisplayYear(title.year),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(.84f),
                    )
                }
                if (title.kind.name.isNotBlank()) {
                    Text(
                        title.kind.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(.84f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun TitleRow(
    title: DiscoverTitle,
    index: Int = -1,
    click: () -> Unit,
) {
    val label = title.title.ifBlank { "未命名影视" }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开详情",
                onClick = click,
            )
            .semantics { contentDescription = "$label，打开详情" }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index >= 0) {
            Text(
                nightIndexText(index),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary.copy(alpha = .45f),
                maxLines = 1,
                modifier = Modifier.width(36.dp),
            )
        }
        Box(
            Modifier
                .width(56.dp)
                .aspectRatio(2f / 3f)
                .clip(NightSailCardShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label.take(1),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (title.poster.isNotBlank()) {
                AsyncImage(
                    title.poster,
                    label,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    listOf(
                        discoverDisplayYear(title.year),
                        title.kind.name,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                discoverDisplayRating(title.rating)
                    .takeIf { it.isNotBlank() }
                    ?.let { rating ->
                        dev.yingzhou.app.ui.YzRating(rating)
                    }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecommendDetailScreen(
    title: DiscoverTitle,
    detail: DiscoverDetail?,
    loading: Boolean,
    groups: List<dev.yingzhou.app.ui.player.SourceSearchGroup>,
    searching: Boolean,
    error: String,
    selectedSeason: DiscoverSeason?,
    seasonLoading: Boolean,
    onSeason: (Int) -> Unit,
    onCancel: () -> Unit,
    onBack: () -> Unit,
    onFind: () -> Unit,
    onPlay: (dev.yingzhou.app.ui.player.SourceSearchResult) -> Unit,
    state: RecommendState,
    vm: RecommendViewModel,
) {
    val info = detail?.title ?: title
    val detailList = rememberLazyListState()
    val hitGroups = remember(groups) {
        groups.filter { it.items.isNotEmpty() }
    }
    val failedGroups = remember(groups) {
        groups.count { it.items.isEmpty() && it.error != null }
    }
    val playableGroups = remember(hitGroups) {
        hitGroups.map { group ->
            group to group.items.distinctBy {
                "${it.vod.vodId}|${it.vod.vodName}|${it.vod.typeName}"
            }
        }
    }
    val exactIds = state.playbackExactIds
    val foundCount = remember(groups) {
        groups.sumOf { it.items.size }
    }
    val playbackProgress by remember(
        state.playbackSearched,
        state.playbackTotal,
    ) {
        derivedStateOf {
            if (state.playbackTotal <= 0) {
                0f
            } else {
                (
                    state.playbackSearched.toFloat() /
                        state.playbackTotal.toFloat()
                    ).coerceIn(0f, 1f)
            }
        }
    }
    // LazyColumn 的 content 是 LazyListScope（非 @Composable），remember 必须在此上提计算。
    val seasons = remember(detail?.seasons) {
        detail?.seasons.orEmpty()
            .distinctBy { it.number }
            .sortedBy { it.number }
    }
    val cast = remember(detail?.cast) {
        detail?.cast.orEmpty().distinctBy { "${it.name}|${it.role}" }
    }
    val episodeDetailsBySeason = remember(selectedSeason, seasons) {
        selectedSeason?.let { selected ->
            mapOf(
                selected.number to selected.episodeDetails
                    .distinctBy {
                        "${it.number}|${it.name}"
                    }
                    .sortedBy { it.number },
            )
        }.orEmpty()
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent),
                title = {
                    Text(
                        title.title.ifBlank { "影视详情" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            dev.yingzhou.app.ui.appGlyph("arrow"),
                            "返回",
                        )
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(padding),
            state = detailList,
            contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
        ) {
            item(key = "detail-header") {
              // 海报/标题上浮压住头图下缘（与站源详情同一排版），不再头图与海报上下堆叠留白。
              Box(Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(264.dp)
                        .align(Alignment.TopStart)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    val image = detail?.title?.let {
                        it.backdrop.ifBlank { it.poster }
                    }.orEmpty().ifBlank {
                        title.backdrop.ifBlank { title.poster }
                    }
                    if (image.isNotBlank()) {
                        AsyncImage(
                            image,
                            info.title.ifBlank { title.title },
                            Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Text(
                            info.title.ifBlank { "未命名影视" }.take(2),
                            Modifier.align(Alignment.Center),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surface.copy(alpha = .55f),
                                    ),
                                ),
                            ),
                    )
                }

                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = dev.yingzhou.app.ui.YzSpace.page,
                            end = dev.yingzhou.app.ui.YzSpace.page, top = 208.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PosterCard(
                        detail?.title ?: title,
                        Modifier.width(104.dp),
                    ) { }
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            title.title.ifBlank { "未命名影视" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            discoverDisplayRating(info.rating)
                                .takeIf { it.isNotBlank() }
                                ?.let { rating ->
                                    dev.yingzhou.app.ui.YzRating(rating)
                                }
                            Text(
                                listOf(
                                    discoverDisplayYear(info.year),
                                    info.genres.joinToString(" / "),
                                ).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            info.overview.ifBlank {
                                if (loading) "正在载入影视资料…" else "暂无简介"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Button(
                            onClick = if (searching) onCancel else onFind,
                            shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp),
                        ) {
                            Text(if (searching) "停止找源" else "按所选范围找源播放")
                        }
                        if (!searching && groups.isEmpty() && error.isBlank() && state.playbackTotal == 0) {
                            Text(
                                "不会自动搜索播放源，点上方按钮才开始找源。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
              }
                if (loading) {
                    LinearProgressIndicator(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    DetailInfoSkeleton()
                }

                if (detail?.error?.isNotBlank() == true) {
                    Text(
                        detail.error,
                        Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    RecommendSourceScopeBar(state, vm)
                    if (searching || state.playbackTotal > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            if (searching) {
                                "正在找源 ${state.playbackSearched}/${state.playbackTotal} 个站源 · 已找到 $foundCount 条"
                            } else {
                                "已搜 ${state.playbackSearched}/${state.playbackTotal} 个站源 · 找到 $foundCount 条"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (searching && state.playbackTotal > 0) {
                            LinearProgressIndicator(
                                progress = { playbackProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                            )
                        }
                    }
                }
            }

            if (error.isNotBlank()) {
                item(key = "playback-error") {
                    Text(
                        error,
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            playableGroups.forEach { (group, displayItems) ->
                val sourceKey = group.source.id
                    .ifBlank { group.source.name }
                    .ifBlank { group.source.groupName }

                item(key = "playback:$sourceKey:header") {
                    Text(
                        "${group.source.groupName} · ${group.source.name} · ${group.items.size} 项",
                        Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                items(
                    count = minOf(30, displayItems.size),
                    key = { index ->
                        val result = displayItems[index]
                        "playback:$sourceKey:${result.vod.vodId}|${result.vod.vodName}|${result.vod.typeName}"
                    },
                    contentType = { "playback-row" },
                ) { index ->
                    val result = displayItems[index]
                    val resultLabel = listOf(
                        result.vod.vodName,
                        result.vod.typeName,
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                        .ifBlank { "未命名条目" }
                    TextButton(
                        onClick = { onPlay(result) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                    ) {
                        Icon(
                            dev.yingzhou.app.ui.appGlyph("play"),
                            "播放",
                            Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            resultLabel +
                                if (
                                    (group.source.id + "|" + result.vod.vodId) in exactIds
                                ) {
                                    " · 精确匹配"
                                } else {
                                    ""
                                },
                            Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (group.items.size > 30) {
                    item(key = "playback:$sourceKey:more") {
                        Text(
                            "该源还有 ${group.items.size - 30} 项未展示，可换更精确的片名再找",
                            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (failedGroups > 0 && !searching) {
                item(key = "playback-failed") {
                    Text(
                        "$failedGroups 个站源无结果或搜索失败（超时/失效），可换范围重试",
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            detail?.let { d ->
                if (cast.isNotEmpty()) {
                    item(key = "cast") {
                        Text(
                            "演员",
                            Modifier.padding(start = 16.dp, top = 24.dp),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        LazyRow(
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 12.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(
                                cast,
                                key = { "cast:${it.name}|${it.role}" },
                                contentType = { "cast" },
                            ) { person ->
                                PersonCard(
                                    person.name,
                                    person.role,
                                    person.photo,
                                )
                            }
                        }
                    }
                }

                if (d.crew.isNotEmpty()) {
                    item(key = "crew") {
                        Text(
                            "导演 · " + d.crew.joinToString("、") { it.name },
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (seasons.isEmpty()) {
                    item(key = "seasons-empty") {
                        Text(
                            "剧季与集数",
                            Modifier.padding(
                                start = 16.dp,
                                top = 24.dp,
                                bottom = 8.dp,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            when {
                                d.error.contains("未配置") || d.error.contains("已关闭") ->
                                    "配置 TMDB 后这里会显示每季集数与分集资料。点右上角设置填入 API Read Access Token 并打开集成即可；现在也可直接按所选范围找源播放。"

                                d.error.isNotBlank() ->
                                    "TMDB 未匹配到这部作品，暂无季集资料。可换个片名搜索，或直接按所选范围找源播放。"

                                else ->
                                    "这是电影或 TMDB 未提供季集信息，选集请在找源结果里进详情页用站源线路。"
                            },
                            Modifier.padding(horizontal = 16.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    item(key = "seasons-header") {
                        Text(
                            "剧季与集数",
                            Modifier.padding(
                                start = 16.dp,
                                top = 24.dp,
                                bottom = 8.dp,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                seasons.forEach { season ->
                    val expanded = selectedSeason?.number == season.number
                    val prefix = "season:${season.number}"
                    val details = episodeDetailsBySeason[season.number].orEmpty()

                    item(key = "$prefix:header") {
                        Surface(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = if (expanded) "收起分集" else "展开分集",
                                    onClick = { onSeason(season.number) },
                                )
                                .heightIn(min = 48.dp),
                            color = Color.Transparent,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                .5.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f),
                            ),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        season.name.ifBlank { "第${season.number}季" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${season.episodes} 集 · ${
                                            season.airDate.ifBlank { "播出日期未知" }
                                        }",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (seasonLoading && expanded) {
                                    CircularProgressIndicator(
                                        Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        dev.yingzhou.app.ui.appGlyph("expand"),
                                        if (expanded) "收起分集" else "展开分集",
                                        Modifier
                                            .size(20.dp)
                                            .rotate(if (expanded) 180f else 0f),
                                    )
                                }
                            }
                        }
                    }

                    if (expanded) {
                        if (details.isEmpty() && seasonLoading) {
                            item(key = "$prefix:loading") {
                                Text(
                                    "正在载入分集资料…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(
                                        horizontal = 32.dp,
                                        vertical = 8.dp,
                                    ),
                                )
                            }
                        }
                        if (details.isEmpty() && !seasonLoading) {
                            item(key = "$prefix:empty") {
                                Text(
                                    "暂无可用分集资料",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(
                                        horizontal = 32.dp,
                                        vertical = 8.dp,
                                    ),
                                )
                            }
                        }
                        items(
                            details,
                            key = {
                                "$prefix:episode:${it.number}|${it.name}"
                            },
                            contentType = { "episode" },
                        ) { episode ->
                            val episodeMeta = listOf(
                                episode.airDate,
                                episode.rating
                                    .takeIf { it.isNotBlank() }
                                    ?.let { "评分 ${discoverDisplayRating(it)}" }
                                    .orEmpty(),
                            ).filter { it.isNotBlank() }.joinToString(" · ")
                            ListItem(
                                headlineContent = {
                                    Text(
                                        "${episode.number}. ${
                                            episode.name.ifBlank { "未命名分集" }
                                        }",
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        episodeMeta.ifBlank { "播出资料暂缺" },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 16.dp),
                                tonalElevation = 0.dp,
                            )
                        }
                    }
                }

                item(key = "plot-and-info") {
                    Text(
                        "剧情与资料",
                        Modifier.padding(start = 16.dp, top = 24.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        d.title.overview.ifBlank { "暂无简介" },
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(
                            d.status,
                            discoverDisplayRuntime(d.runtime),
                            d.countries,
                            d.nextAir,
                        ).filter { it.isNotBlank() }.joinToString(" · ")
                            .ifBlank { "资料信息暂缺" },
                        Modifier.padding(horizontal = 16.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonCard(
    name: String,
    role: String,
    photo: String,
) {
    val displayName = name.ifBlank { "未知演员" }
    Column(
        Modifier
            .width(72.dp)
            .heightIn(min = 96.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .size(60.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                displayName.take(1),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (photo.isNotBlank()) {
                AsyncImage(
                    photo,
                    "$displayName 头像",
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Text(
            displayName,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
        Text(
            role.ifBlank { "演员" },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiscoverShelfSkeleton() {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        DiscoverSkeletonBar(
            Modifier
                .width(128.dp)
                .height(20.dp),
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(
                count = 4,
                key = { "skeleton-card:$it" },
                contentType = { "skeleton-card" },
            ) {
                Column(
                    Modifier.width(112.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    DiscoverSkeletonBar(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(2f / 3f),
                    )
                    DiscoverSkeletonBar(
                        Modifier
                            .fillMaxWidth(.82f)
                            .height(14.dp),
                    )
                    DiscoverSkeletonBar(
                        Modifier
                            .fillMaxWidth(.48f)
                            .height(12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailInfoSkeleton() {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        DiscoverSkeletonBar(
            Modifier
                .fillMaxWidth(.72f)
                .height(14.dp),
        )
        DiscoverSkeletonBar(
            Modifier
                .fillMaxWidth()
                .height(12.dp),
        )
        DiscoverSkeletonBar(
            Modifier
                .fillMaxWidth(.86f)
                .height(12.dp),
        )
    }
}

@Composable
private fun DiscoverSkeletonBar(modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .78f)),
    )
}

private fun shelfStableKey(shelf: DiscoverShelf): String {
    return "${shelf.key.ifBlank { "title" }}|${shelf.title.ifBlank { "untitled" }}"
}

@Composable
internal fun rememberRecommendViewModel(): RecommendViewModel {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { DiscoverPreferences(context) }
    val config = remember { prefs.read() }
    return viewModel(
        key = "public-film-discovery",
        factory = object : androidx.lifecycle.ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(
                modelClass: Class<T>,
            ): T {
                require(
                    modelClass.isAssignableFrom(
                        RecommendViewModel::class.java,
                    ),
                )
                @Suppress("UNCHECKED_CAST")
                return RecommendViewModel(
                    DiscoverRepository(context, config),
                ) as T
            }
        },
    )
}
