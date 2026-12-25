package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.style.TextOverflow
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.Vod
import kotlinx.coroutines.launch
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.player.PlayerSearchScope
import dev.yingzhou.app.ui.search.searchPageColor
import dev.yingzhou.app.ui.search.searchPanelColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenDetail: (Vod) -> Unit = {},
    vm: SearchViewModel = viewModel(),
    onOpenSourceResult: ((SourceSearchResult) -> Unit)? = null,
    onStartResults: (() -> Unit)? = null,
    onOpenDiscover: (() -> Unit)? = null,
    onOpenInterfaces: (() -> Unit)? = null,
) {
    val showResults by vm.showResults.collectAsState()
    // 榜单货架直显复用发现页同一 VM（同 key 共享缓存），不新编接口/数据。
    val discoverVm = dev.yingzhou.app.ui.recommend.rememberRecommendViewModel()
    val discoverState by discoverVm.state.collectAsState()
    LaunchedEffect(onOpenDiscover != null) {
        if (onOpenDiscover != null) discoverVm.load()
    }
    // 详情归属隔离：只有本页点海报打开的详情才接管搜索页，榜单墙残留状态不串页。
    var discoverOpenedHere by rememberSaveable { mutableStateOf(false) }
    val discoverDetail = discoverState.selected
    if (onOpenDiscover != null && discoverOpenedHere && discoverDetail != null) {
        BackHandler { discoverOpenedHere = false; discoverVm.closeDetail() }
        dev.yingzhou.app.ui.recommend.RecommendDetailScreen(
            discoverDetail, discoverState.detail, discoverState.detailLoading,
            discoverState.playback, discoverState.playbackLoading, discoverState.playbackError,
            discoverState.selectedSeason, discoverState.seasonLoading,
            discoverVm::loadSeason,
            onCancel = discoverVm::cancelPlaybackSearch,
            onBack = { discoverOpenedHere = false; discoverVm.closeDetail() },
            onFind = { discoverVm.findPlayback(discoverDetail) },
            onPlay = { result ->
                discoverVm.play(result)
                discoverVm.takePlayback()?.let { hit ->
                    if (onOpenSourceResult != null) onOpenSourceResult(hit)
                    else onOpenDetail(hit.vod)
                }
            },
            state = discoverState, vm = discoverVm,
        )
        return
    }

    // Old call sites still get two mutually exclusive pages; navigation hosts use two routes.
    if (onStartResults == null && showResults) {
        SearchResultsScreen(vm, onBack = {}, onOpenDetail = onOpenDetail, onOpenSourceResult = onOpenSourceResult)
        return
    }

    // 输入页只关心来源列表，结果计数、进度等变化无需重新构建整个输入面板。
    val searchState = vm.state.collectAsState()
    val sources by remember(searchState) {
        derivedStateOf { searchState.value.sources }
    }

    val form by vm.form.collectAsState()
    val savedRecent by vm.recent.collectAsState()
    val catalogLoading by vm.catalogLoading.collectAsState()
    val catalogError by vm.catalogError.collectAsState()

    // 保持存储中的原始关键词和先后顺序，删除时仍使用原记录值。
    val recent = remember(savedRecent) {
        savedRecent.filter { it.isNotBlank() }.distinct()
    }

    var clearConfirm by rememberSaveable(recent.isEmpty()) {
        mutableStateOf(false)
    }

    val dismissInput = rememberDismissSearchInput()
    val snackbarHostState = remember { SnackbarHostState() }
    val undoScope = rememberCoroutineScope()
    val ready = !catalogLoading && catalogError == null
    val needsSelection = form.scope == PlayerSearchScope.SELECTED && form.selected.isEmpty()
    val historyEnabled = ready && !needsSelection
    val currentKeyword = remember(form.keyword) { form.keyword.trim() }

    val submit: (String) -> Unit = { word ->
        // 直接交给 ViewModel，以提交时的实际范围、已选来源和快速选项为准。
        if (vm.submitSearch(word)) {
            dismissInput()
            onStartResults?.invoke()
        }
    }

    val back = {
        dismissInput()
        vm.cancelSearch()
        onBack()
    }

    val refresh: () -> Unit = {
        dismissInput()
        vm.refreshSources()
    }

    BackHandler(onBack = back)

    // 输入建议只来自本机历史（真实数据，不编造热门）：打字只做本地匹配，
    // 不发任何请求；点选一条才提交搜索。
    val suggestions = remember(recent, currentKeyword) {
        dev.yingzhou.app.ui.search.searchHistorySuggestions(recent, currentKeyword)
    }

    // 优化27-A：来源为空分清「没配接口」与「目录没刷出来」，前者直达接口
    // 管理，不让用户对着刷新键打转。
    val interfaceState by dev.yingzhou.app.AppGraph.content.subscriptions.state.collectAsState()
    val localState by dev.yingzhou.app.AppGraph.content.local.state.collectAsState()
    val noInterfaces = interfaceState.configs.isEmpty() &&
        localState.entries.isEmpty() &&
        !dev.yingzhou.app.AppGraph.settings.hasCms &&
        !dev.yingzhou.app.AppGraph.settings.hasSource
    val catalogNotice = catalogError ?: if (ready && sources.isEmpty()) {
        dev.yingzhou.app.ui.JourneyRules.searchCatalogEmptyHint(hasAnyInterface = !noInterfaces)
    } else {
        null
    }

    val searchOffline = dev.yingzhou.app.ui.rememberNetworkNotice() != null
    // 横屏内容收进最大宽居中（内页统一规则），表单/历史/榜单不整宽拉伸。
    val sidePadding = dev.yingzhou.app.ui.medialist.InnerPageRules.sidePaddingDp(
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
        dev.yingzhou.app.ui.YzSpace.page.value.toInt()).dp
    // 优化56 路C：货架过滤/去重只在数据变时算（remember 须在
    // LazyColumn 外）。此前 Lazy 作用域内每次重组全量重算、新列表
    // 身份让 LazyRow 逐项比对，榜单墙滚动白付组合期计算。
    val discoverShelves = remember(discoverState.shelves) {
        discoverState.shelves
            .filter { it.items.isNotEmpty() }
            .distinctBy { it.key.ifBlank { it.title } }
            .take(8)
    }
    Scaffold(containerColor = Color.Transparent, snackbarHost = { SnackbarHost(snackbarHostState) }, topBar = { MediaTopBar("搜索", back) }) { padding ->
        LazyColumn(Modifier.fillMaxSize()
            .padding(padding)
            .consumeWindowInsets(padding)
            .background(searchPageColor(wallpaperThrough = true))
            .navigationBarsPadding()
            .imePadding(),
            contentPadding = PaddingValues(start = sidePadding, end = sidePadding, top = 8.dp, bottom = 22.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current),
            verticalArrangement = Arrangement.spacedBy(9.dp)) {
            if (searchOffline) {
                item(key = "search-offline", contentType = "offline-banner") {
                    dev.yingzhou.app.ui.YzOfflineBanner()
                }
            }
            item(key = "search-form", contentType = "search-form-panel") {
                // 搜索区收进一张面板：关键词/范围/快速开关同组，不再整宽平铺。
                Column(Modifier.fillMaxWidth().searchGlassPanel().padding(vertical = 4.dp)) {
                    // 定稿预览：页头只留返回+「搜索」，不再大字页眉占首屏；
                    // 准备来源时一行小字明示，打字不发请求。
                    if (catalogLoading) Text(
                        "正在准备搜索来源…",
                        Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    PlayerSearchForm(sources, form, vm::updateForm,
                        onSubmit = { submit(vm.form.value.keyword) },
                        onRefresh = vm::refreshSources, enabled = ready, wallpaperThrough = true)

                    if (catalogLoading) {
                        Column(
                            Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LinearProgressIndicator(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                    }
                }

                catalogNotice?.let { error ->
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()
                        .clip(NightSailPanelShape)
                        .background(searchPanelColor(wallpaperThrough = true))
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(error,
                            Modifier.weight(1f)
                                .padding(end = 8.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (catalogError != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            style = MaterialTheme.typography.bodyMedium)
                        if (catalogError == null && noInterfaces && onOpenInterfaces != null) {
                            TextButton(
                                onClick = onOpenInterfaces,
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            ) { Text("去添加接口") }
                        } else TextButton(
                            onClick = refresh,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                        ) { Text("重试") }
                    }
                }
            }

            // 29：搜索历史放在推荐货架上方（搜索控制区之后、第一个货架之前）；
            // 无历史时整块不渲染不占位，点击/单删/清空逻辑不变。
            if (recent.isNotEmpty()) {
                item(
                    key = "search-history",
                    contentType = "search-history-panel",
                ) {
                    Column(Modifier.fillMaxWidth().searchGlassPanel().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.yingzhou.app.ui.YzGlassIconTile(
                                kind = dev.yingzhou.app.ui.YzIconKind.HISTORY,
                                size = dev.yingzhou.app.ui.YzIconTileSize.compact)
                            Text("搜索历史",
                                Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)

                            Text(
                                "${recent.size} 条",
                                Modifier.padding(end = 8.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            TextButton(onClick = {
                                dismissInput()
                                clearConfirm = true
                            }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                colors = ButtonDefaults.textButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error.copy(alpha = .85f))) {
                                Text("清空")
                            }
                        }

                        // 历史紧凑胶囊行：横向流式排布，不再一条占一整行。
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            recent.forEachIndexed { historyIndex, word ->
                                key(word) {
                                    SearchHistoryChip(
                                        word = word,
                                        index = historyIndex,
                                        isSelected = currentKeyword.isNotEmpty() &&
                                            currentKeyword == word.trim(),
                                        enabled = historyEnabled,
                                        onSearch = { submit(word) },
                                        onRemove = { vm.history.remove(word) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (suggestions.isNotEmpty()) item(
                key = "search-suggestions",
                contentType = "search-suggestions-panel",
            ) {
                Column(Modifier.fillMaxWidth().searchGlassPanel().padding(vertical = 8.dp)) {
                    Text("历史建议",
                        Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    suggestions.forEachIndexed { suggestionIndex, word ->
                        key(word) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(enabled = historyEnabled, role = Role.Button,
                                    onClickLabel = "搜索历史建议",
                                    onClick = { submit(word) })
                                .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text(
                                    nightIndexText(suggestionIndex),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = .5f),
                                    maxLines = 1,
                                )
                                Text(word, Modifier.weight(1f), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (historyEnabled) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                            .copy(alpha = dev.yingzhou.app.ui.YzAlpha.disabled)
                                    })
                                Icon(
                                    dev.yingzhou.app.ui.appGlyph("search"),
                                    contentDescription = null,
                                    modifier = Modifier.size(dev.yingzhou.app.ui.YzIcon.inline),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 05：删榜单墙入口卡，榜单数据在搜索页直接显示（多货架横滑海报）。
            // 数据来自发现页同一数据层（豆瓣/TMDB 等真实榜单），失败货架隐藏不编数据；
            // 点海报进发现详情（可找源播放），点货架标题进榜单墙本体看全部。
            if (onOpenDiscover != null) {
                val shelves = discoverShelves
                if (discoverState.loading && shelves.isEmpty()) {
                    item(key = "search-shelves-skeleton", contentType = "search-shelf") {
                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("榜单加载中…", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                items(4, key = { "shelf-skeleton:$it" },
                                    contentType = { "shelf-skeleton" }) {
                                    Box(Modifier.width(84.dp).aspectRatio(2f / 3f)
                                        .clip(NightSailCardShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant
                                            .copy(alpha = .55f)))
                                }
                            }
                        }
                    }
                }
                if (!discoverState.loading && shelves.isEmpty()) {
                    item(key = "search-shelves-error", contentType = "search-shelf") {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (discoverState.error.isNotBlank()) "榜单暂时加载失败"
                                else "榜单暂时没有内容", Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { discoverVm.load(true) },
                                modifier = Modifier.heightIn(min = 48.dp)) { Text("重新加载") }
                        }
                    }
                }
                shelves.forEach { shelf ->
                    item(key = "search-shelf:${shelf.key.ifBlank { shelf.title }}",
                        contentType = "search-shelf") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(role = Role.Button,
                                    onClickLabel = "查看全部${shelf.title}") {
                                    dismissInput(); onOpenDiscover()
                                }
                                .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(shelf.title.ifBlank { "榜单" },
                                    Modifier.weight(1f), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                Text("全部 ›",
                                    Modifier.clip(NightSailCardShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .72f))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f), NightSailCardShape)
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            // 优化56 路C：每架去重/截断 remember 化（同上，
                            // 不随父层重组重算、新身份不触发 LazyRow 比对）。
                            val shelfItems = remember(shelf) {
                                shelf.items.distinctBy {
                                    it.key.ifBlank { "${it.provider}|${it.providerId}|${it.title}|${it.year}" }
                                }.take(20)
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                items(shelfItems,
                                    key = { it.key.ifBlank {
                                        "${it.provider}|${it.providerId}|${it.title}|${it.year}" } },
                                    contentType = { "search-shelf-card" }) { title ->
                                    Column(Modifier.animateItem().width(88.dp)
                                        .shadow(6.dp, NightSailCardShape, clip = false,
                                            ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .16f),
                                            spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .12f))
                                        .clip(NightSailCardShape)
                                        .background(Brush.linearGradient(listOf(
                                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .80f),
                                            MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .55f))))
                                        .border(1.dp, Brush.linearGradient(listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = .30f),
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = .16f))), NightSailCardShape)
                                        .clickable(role = Role.Button,
                                            onClickLabel = "打开${title.title}详情") {
                                            dismissInput(); discoverOpenedHere = true; discoverVm.open(title)
                                        }
                                        .padding(6.dp)) {
                                        MediaPoster(title.poster, title.title,
                                            Modifier.fillMaxWidth())
                                        Text(title.title,
                                            Modifier.padding(top = 6.dp),
                                            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                        val meta = listOf(title.rating, title.year)
                                            .filter { it.isNotBlank() }.joinToString(" · ")
                                        if (meta.isNotBlank()) Text(meta,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (recent.isEmpty()) item(
                key = "search-tips",
                contentType = "search-help-panel",
            ) {
                Column(Modifier.fillMaxWidth().searchGlassPanel().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("怎么搜更准",
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("输入片名、演员或导演名；先用「当前接口」，找不到再切「全部来源」。" +
                        "结果页可按来源筛选，点卡直接进播放（多源先选源）。搜过之后，这里会按历史给出建议。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

        }
    }

    if (clearConfirm && recent.isNotEmpty()) AlertDialog(
        onDismissRequest = { clearConfirm = false },
        title = {
            Text("清空搜索历史？", Modifier.semantics { heading() })
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("将删除此设备保存的全部搜索关键词。")
                Text(
                    "当前共 ${recent.size} 条记录",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val snapshot = recent
                    vm.history.clear()
                    clearConfirm = false
                    undoScope.launch {
                        val result = snackbarHostState.showSnackbar(
                            message = "搜索历史已清空", actionLabel = "撤销",
                            duration = SnackbarDuration.Short)
                        if (result == SnackbarResult.ActionPerformed) vm.history.restore(snapshot)
                    }
                },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text("清空") }
        },
        dismissButton = {
            TextButton(
                onClick = { clearConfirm = false },
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
            ) { Text("取消") }
        },
    )
}

/**
 * 保留历史词胶囊的视觉分组。
 * 关键词与删除按钮是同级触控目标，避免嵌套点击导致删除时误提交搜索。
 */
@Composable
private fun SearchHistoryChip(
    word: String,
    index: Int = -1,
    isSelected: Boolean,
    enabled: Boolean,
    onSearch: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = NightSailCardShape

    val outline = if (isSelected) {
        colors.primary.copy(alpha = 0.58f)
    } else {
        colors.outline.copy(alpha = 0.22f)
    }

    val labelColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        isSelected -> colors.onPrimary
        else -> colors.onSurface
    }

    Row(
        modifier = Modifier.wrapContentWidth()
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(
                if (isSelected) dev.yingzhou.app.ui.yzSelectedBrush(colors.primary)
                else Brush.linearGradient(listOf(
                    colors.surfaceContainerHigh.copy(alpha = .78f),
                    colors.surfaceVariant.copy(alpha = .45f))))
            .border(1.dp, outline, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.widthIn(min = 40.dp, max = 180.dp)
                .heightIn(min = 40.dp)
                .semantics { selected = isSelected }
                .clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = "搜索历史关键词",
                    onClick = onSearch,
                )
                .padding(start = 11.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (index >= 0) Text(
                    nightIndexText(index),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                    // 选中实心面上序号改 onPrimary，不再主色半透压主色底看不清。
                    color = if (isSelected) colors.onPrimary.copy(alpha = .75f)
                        else colors.primary.copy(alpha = .5f),
                    maxLines = 1,
                )
                Text(
                dev.yingzhou.app.ui.medialist.InnerPageRules.selectedLabel(word, isSelected),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (isSelected) {
                    androidx.compose.ui.text.font.FontWeight.SemiBold
                } else {
                    androidx.compose.ui.text.font.FontWeight.Medium
                },
                color = labelColor,
                )
            }
        }

        // 删除独立于搜索目录就绪状态，离线时仍可管理本地历史。
        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                dev.yingzhou.app.ui.appGlyph("close"),
                contentDescription = "删除搜索记录 $word",
                modifier = Modifier.size(16.dp),
                tint = if (isSelected) {
                    colors.onPrimary
                } else {
                    colors.onSurfaceVariant
                },
            )
        }
    }
}

/**
 * 搜索页玻璃面板：深影 + 斜向玻璃面 + 主色→透明渐变描边，
 * 全页面板同源（主搜索/历史/建议/提示），不再各写一套 shadow+border。
 */
@Composable
private fun Modifier.searchGlassPanel(): Modifier {
    val c = MaterialTheme.colorScheme
    return this
        .shadow(3.dp, NightSailPanelShape, clip = false,
            ambientColor = c.primary.copy(alpha = .18f),
            spotColor = c.primary.copy(alpha = .13f))
        .clip(NightSailPanelShape)
        .background(searchPanelColor(wallpaperThrough = true))
        .border(1.dp, Brush.linearGradient(listOf(
            c.primary.copy(alpha = .36f),
            c.outlineVariant.copy(alpha = .16f),
            c.tertiary.copy(alpha = .26f))), NightSailPanelShape)
}
