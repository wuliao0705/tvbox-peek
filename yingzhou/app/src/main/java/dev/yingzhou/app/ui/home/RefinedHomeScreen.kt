package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.ui.*

/** A single persistent page: hero -> categories -> dimensions -> source/tools -> content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpenDetail: (Vod) -> Unit, onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit = {}, onOpenPush: () -> Unit = {},
    onOpenHistory: () -> Unit = {}, onOpenFavorites: () -> Unit = {},
    onOpenCustom: () -> Unit = {}, reloadKey: Int = 0, vm: HomeViewModel = viewModel(),
    previewLayout: HomeLayoutSpec? = null, previewFocus: String? = null) {
    val preview = previewLayout != null
    val home by vm.home.collectAsState()
    val page by vm.page.collectAsState()
    val mode by vm.mode.collectAsState()
    val activeType by vm.activeTypeId.collectAsState()
    val filters by vm.filters.collectAsState()
    val chosen by vm.selectedFilters.collectAsState()
    val more by vm.loadingMore.collectAsState()
    val hasMore by vm.hasMore.collectAsState()
    val banners by vm.banners.collectAsState()
    val pagingError by vm.pagingError.collectAsState()
    var showInterfaces by rememberSaveable { mutableStateOf(false) }
    var showSites by rememberSaveable { mutableStateOf(false) }
    var filtersVisible by rememberSaveable { mutableStateOf(true) }
    val context = LocalContext.current
    val themeStore = remember(context.applicationContext) { HomeThemeStore.get(context) }
    val stored by themeStore.state.collectAsState()
    val layout = previewLayout ?: stored
    val subscriptions = AppGraph.content.subscriptions
    val configState by subscriptions.state.collectAsState()
    val local = AppGraph.content.local
    val localState by local.state.collectAsState()
    val activeGroup = configState.configs.firstOrNull { it.id == configState.selectedConfigId }
    val site = AppGraph.content.selectedSite()
    val source = if (activeGroup != null && site == null) "选择站源" else site?.name
        ?: localState.entries.firstOrNull { it.path == AppGraph.settings.activeSourcePath }?.name
        ?: AppGraph.settings.activeSourcePath.substringAfterLast('/').removeSuffix(".py")
            .ifBlank { if (AppGraph.settings.hasCms) "CMS 接口" else "选择站源" }
    val group = activeGroup?.label ?: localState.groupName
    val selectRefresh = {
        vm.refreshSourceLabel(); vm.loadHome(true)
        filtersVisible = true
    }
    if (!preview) LaunchedEffect(reloadKey) {
        AppGraph.content.awaitReady()
        vm.loadHome()
    }
    if (!preview && showInterfaces) InterfacePicker(onDismiss = { showInterfaces = false }, onSelected = {
        showInterfaces = false; selectRefresh()
    }, onManage = { showInterfaces = false; onOpenSettings() })
    if (!preview && showSites) SitePicker(onDismiss = { showSites = false }, onSelected = {
        showSites = false; selectRefresh()
    }, onManage = { showSites = false; if (subscriptions.selectedConfigId() == "local") onOpenCustom() else onOpenSettings() },
        onContentsChanged = { vm.refreshSourceLabel(); vm.loadHome(true) })

    val data = (home as? LoadState.Success<HomeData>)?.data
    val content = if (mode == HomeViewModel.Mode.CATEGORY) (page as? LoadState.Success<PageData>)?.data?.list.orEmpty()
        else data?.list.orEmpty()
    val grid = rememberLazyGridState()
    val nearingEnd by remember { derivedStateOf {
        val count = grid.layoutInfo.totalItemsCount
        count > 0 && (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= count - 5
    } }
    if (!preview) LaunchedEffect(nearingEnd, hasMore, more, mode) {
        if (nearingEnd && hasMore && !more && mode == HomeViewModel.Mode.CATEGORY) vm.loadMore()
    }
    if (!preview) LaunchedEffect(activeType) {
        // Both category rows and the same hero remain mounted; keep new results reachable.
        if (activeType.isNotBlank() && grid.firstVisibleItemIndex > 0) grid.scrollToItem(0)
    }
    val heroShown = layout.heroStyle != "none" && (banners.isNotEmpty() || home is LoadState.Loading)
    val filtersShown = mode == HomeViewModel.Mode.CATEGORY && filters.isNotEmpty() && filtersVisible
    // Scroll on section changes, never on every slider tick. Each preview owns its own grid.
    if (preview && previewFocus != null) LaunchedEffect(previewFocus, heroShown, filtersShown) {
        grid.scrollToItem(previewItemIndex(previewFocus, heroShown, filtersShown))
    }
    HomeThemeScope(layout) {
    val d = layout.detail
    val columns = if (d.active && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600 &&
        layout.cardStyle !in setOf("list", "landscape")) d.n("wideColumns").roundToInt() else layout.effectiveColumns
    LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid,
        modifier = Modifier.fillMaxSize().then(if (preview) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(start = d.n("pageInsetDp").dp, end = d.n("pageInsetDp").dp, bottom = 22.dp + LocalBottomBarClearance.current),
        horizontalArrangement = Arrangement.spacedBy(d.n("columnGapDp").dp), verticalArrangement = Arrangement.spacedBy(d.n("rowGapDp").dp)) {
        if (heroShown)
            item(key = "persistent-hero", span = { GridItemSpan(maxLineSpan) }) {
                if (banners.isNotEmpty()) HomePosterCarousel(banners, onOpenDetail, layout)
                else Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { CircularProgressIndicator() }
            }
        item(key = "primary-categories", span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(d.n("tagGapDp").dp), contentPadding = PaddingValues(vertical = d.n("tagShadowDp").dp/2)) {
                item { HomeCategoryPill("精选", mode == HomeViewModel.Mode.HOME, { if (!preview) vm.backToHome() }) }
                items(data?.classes.orEmpty().distinctBy { it.typeId }, key = { it.typeId }) { category ->
                    HomeCategoryPill(category.typeName, mode == HomeViewModel.Mode.CATEGORY && activeType == category.typeId,
                        onClick = { if (!preview) { filtersVisible = true; vm.openCategory(category.typeId, category.typeName) } })
                }
            }
        }
        if (filtersShown)
            item(key = "secondary-dimensions", span = { GridItemSpan(maxLineSpan) }) {
                // Context identity resets only the inner viewport; selected tokens remain owned by the VM.
                key(activeType, site?.id, activeGroup?.id) {
                    HomeThemeFilters(filters, chosen, { k, v -> if (!preview) vm.setFilter(k, v) }, { if (!preview) vm.clearFilters() }, layout.filterStyle)
                }
            }
        item(key = "site-and-scroll-tools", span = { GridItemSpan(maxLineSpan) }) {
            HomeSourceToolbar(source, group, content.size,
                filterVisible = filtersVisible, hasFilters = mode == HomeViewModel.Mode.CATEGORY && filters.isNotEmpty(),
                onToggleFilter = { filtersVisible = !filtersVisible }, onSite = { showSites = true },
                onInterface = { showInterfaces = true }, onSearch = onOpenSearch, onPush = onOpenPush,
                onHistory = onOpenHistory, onFavorites = onOpenFavorites, onRefresh = { if (!preview) vm.refreshCurrent() })
        }
        val state = if (mode == HomeViewModel.Mode.CATEGORY) page else home
        when (state) {
            is LoadState.Idle, is LoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { LoadingBlock("正在加载片目…") }
            is LoadState.Failure -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBlock(state.message, state.detail, { if (!preview) vm.refreshCurrent() }) }
            is LoadState.Success<*> -> {
                if (content.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyBlock("暂时没有片目", "切换分类、调整筛选或刷新当前站点。") }
                itemsIndexed(content, key = { index, vod -> "vod:$index:${vod.vodId.take(96)}" },
                    span = { index, _ -> GridItemSpan(if (layout.cardStyle == "magazine" && index % 6 == 0) maxLineSpan else 1) }) { index, vod ->
                    if (d.active || layout.cardStyle in setOf("square", "overlay", "magazine")) {
                        StudioCard(vod, layout, layout.cardStyle == "magazine" && index % 6 == 0, Modifier) { onOpenDetail(vod) }
                    } else VodCard(vod, { onOpenDetail(vod) })
                }
                if (more) item(span = { GridItemSpan(maxLineSpan) }) { LoadingBlock("正在加载下一页…") }
                if (pagingError.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) { Text(pagingError, color = MaterialTheme.colorScheme.error) }
                if (mode == HomeViewModel.Mode.CATEGORY && !hasMore && content.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("已显示 ${content.size} 部", Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    }
}

internal fun previewItemIndex(target: String, hasHero: Boolean, hasFilters: Boolean): Int {
    val tags = if (hasHero) 1 else 0
    val source = tags + if (hasFilters) 2 else 1
    return when (target) {
        "cards" -> source + 1
        "tags" -> tags
        "filters" -> tags + 1
        "source" -> source
        else -> 0
    }
}
