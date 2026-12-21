package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val sections by vm.sections.collectAsState()
    val pagingError by vm.pagingError.collectAsState()
    val folderStack by vm.folderStack.collectAsState()
    // 文件夹页内展开：点文件夹不推新页面，内容区替换为子列表；普通片照常进详情/播放。
    val openItem: (Vod) -> Unit = { vod ->
        if (!preview && vod.isFolder) vm.openFolder(vod) else onOpenDetail(vod)
    }
    if (!preview) BackHandler(enabled = folderStack.isNotEmpty()) { vm.backFolder() }
    var showInterfaces by rememberSaveable { mutableStateOf(false) }
    var showSites by rememberSaveable { mutableStateOf(false) }
    var filtersVisible by rememberSaveable { mutableStateOf(true) }
    val context = LocalContext.current
    val sectionStore = remember(context) { dev.yingzhou.app.convenience.SectionEditStore(context) }
    val themeStore = remember(context.applicationContext) { HomeThemeStore.get(context) }
    val stored by themeStore.state.collectAsState()
    val layout = previewLayout ?: stored
    val subscriptions = AppGraph.content.subscriptions
    val configState by subscriptions.state.collectAsState()
    val local = AppGraph.content.local
    val localState by local.state.collectAsState()
    val activeGroup = configState.configs.firstOrNull { it.id == configState.selectedConfigId }
    val site = AppGraph.content.selectedSite()
    val source = if (activeGroup != null && site == null) "选择站源" else site?.name?.takeIf { it.isNotBlank() }
        ?: localState.entries.firstOrNull { it.path == AppGraph.settings.activeSourcePath }?.name?.takeIf { it.isNotBlank() }
        ?: dev.yingzhou.app.data.FriendlySourceName.of(AppGraph.settings.activeSourcePath,
                if (AppGraph.settings.hasCms) "CMS 接口" else "选择站源")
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
    val content = if (mode == HomeViewModel.Mode.CATEGORY || mode == HomeViewModel.Mode.FOLDER) (page as? LoadState.Success<PageData>)?.data?.list.orEmpty()
        else data?.list.orEmpty()
    val grid = rememberLazyGridState()
    // 距底 15 项提前预取（旧版 5 项，快滑到底等请求）；含页眉项故比网格口径略大。
    val nearingEnd by remember { derivedStateOf {
        val count = grid.layoutInfo.totalItemsCount
        count > 0 && (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= count - 15
    } }
    if (!preview) LaunchedEffect(nearingEnd, hasMore, more, mode) {
        if (nearingEnd && hasMore && !more && (mode == HomeViewModel.Mode.CATEGORY || mode == HomeViewModel.Mode.FOLDER)) vm.loadMore()
    }
    if (!preview) LaunchedEffect(sections) {
        if (sections.isNotEmpty()) sectionStore.noteSeen(
            dev.yingzhou.app.convenience.SectionCatalogs.PAGE_HOME_RAILS, sections.map { it.title })
    }
    if (!preview) LaunchedEffect(activeType, chosen, folderStack.size) {
        // Both category rows and the same hero remain mounted; keep new results reachable.
        if ((activeType.isNotBlank() || folderStack.isNotEmpty()) && grid.firstVisibleItemIndex > 0) grid.scrollToItem(0)
    }
    if (!preview) LaunchedEffect(content) { dev.yingzhou.app.ui.imaging.CoverUrl.prefetch(context, content.take(18).map { it.vodPic }) }
    val homeBlocks = remember { sectionStore.read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_HOME) }
    val railLayout = remember { sectionStore.read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_HOME_RAILS) }
    fun blockShown(key: String) = preview || key !in homeBlocks.hidden
    // 切分类/筛选加载中轮播整段收起：旧横幅已在 VM 清空，不留转圈大盒遮挡二级分类行，
    // 新横幅到达再展开；首页首载同理不占位。
    val heroShown = blockShown("hero") && layout.heroStyle != "none" && (banners.isNotEmpty() || preview)
    val filtersShown = mode == HomeViewModel.Mode.CATEGORY && filters.isNotEmpty() && filtersVisible
    // Scroll on section changes, never on every slider tick. Each preview owns its own grid.
    if (preview && previewFocus != null) LaunchedEffect(previewFocus, heroShown, filtersShown) {
        grid.scrollToItem(previewItemIndex(previewFocus, heroShown, filtersShown))
    }
    HomeThemeScope(layout) {
    val d = layout.detail
    // 沉浸式氛围层：主题色从状态栏后方晕染到 Hero 区，向下溶入页面底色；
    // 只做背景不拦截触摸，胶囊行/Hero 排版与滚动逻辑不变。
    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().height(460.dp).background(Brush.verticalGradient(
        0f to MaterialTheme.colorScheme.primary.copy(alpha = .22f),
        .45f to MaterialTheme.colorScheme.primary.copy(alpha = .08f),
        1f to Color.Transparent)))
    // 左上径向光晕 + 右侧斜向航迹光带：主视觉区有光源方向，不再一层平渐变。
    Box(Modifier.fillMaxWidth().height(380.dp).background(Brush.radialGradient(
        listOf(MaterialTheme.colorScheme.tertiary.copy(alpha = .16f), Color.Transparent),
        center = androidx.compose.ui.geometry.Offset(120f, 40f), radius = 620f)))
    Box(Modifier.align(Alignment.TopEnd).padding(top = 120.dp)
        .width(220.dp).height(90.dp)
        .background(Brush.linearGradient(listOf(
            Color.Transparent,
            MaterialTheme.colorScheme.primary.copy(alpha = .07f),
            Color.Transparent))))
    // 夜航水痕：右上三道斜线拖过氛围层，与货架头/主视觉编号同源。
    NightWake(
        Modifier.align(Alignment.TopEnd).padding(top = 54.dp, end = 10.dp).width(150.dp).height(34.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = .5f),
    )
    val columns = if (d.active && androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600 &&
        layout.cardStyle !in setOf("list", "landscape")) d.n("wideColumns").roundToInt() else layout.effectiveColumns
    val homeOffline = dev.yingzhou.app.ui.rememberIsOffline()
    LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid,
        // safeDrawing 顶/底 inset 避让状态栏、挖孔与系统手势区。
        modifier = Modifier.fillMaxSize().then(if (preview) Modifier else Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))),
        contentPadding = PaddingValues(start = d.n("pageInsetDp").dp, end = d.n("pageInsetDp").dp, bottom = 22.dp + LocalBottomBarClearance.current),
        horizontalArrangement = Arrangement.spacedBy(d.n("columnGapDp").dp), verticalArrangement = Arrangement.spacedBy(d.n("rowGapDp").dp)) {
        if (!preview && homeOffline)
            item(key = "offline-banner", span = { GridItemSpan(maxLineSpan) }) {
                dev.yingzhou.app.ui.YzOfflineBanner()
            }
        // 站点胶囊 + 搜索圆钮独立成行位于 Hero 之上，不再浮压海报顶部（用户：顶部遮挡）。
        item(key = "site-capsule-row", span = { GridItemSpan(maxLineSpan) }) {
            // 夜航页眉：大字排版占左上，站源胶囊沉到标题下；
            // 搜索（最高频）宽胶囊落右下、贴近主视觉的拇指热区。
            Row(
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .shadow(10.dp, NightSailPanelShape, clip = false,
                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .20f),
                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .16f))
                    .clip(NightSailPanelShape)
                    .background(Brush.linearGradient(listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .72f),
                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .42f))))
                    .border(1.dp, Brush.linearGradient(listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = .38f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = .18f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = .30f))), NightSailPanelShape)
                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    NightMasthead(kicker = rememberTimeKicker(), title = rememberTimeGreeting(), titleSize = 30)
                    HomeSiteCapsule(source, group, onClick = { showSites = true })
                }
                Spacer(Modifier.width(10.dp))
                // 主行动：搜索恒右下拇指区、渐变面，与次级站源胶囊拉开层级。
                HomeSearchCircle(onClick = onOpenSearch)
            }
        }
        if (heroShown)
            item(key = "persistent-hero", span = { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth()
                    .shadow(14.dp, NightSailHeroShape, clip = false,
                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .24f),
                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .18f))) {
                    if (banners.isNotEmpty()) {
                        if (layout.heroStyle == "cinema") HomeCinemaHero(banners, layout, openItem)
                        else HomePosterCarousel(banners, openItem, layout)
                    } else Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator() }
                }
            }
        if (blockShown("toolbar")) item(key = "site-and-scroll-tools", span = { GridItemSpan(maxLineSpan) }) {
            HomeSourceToolbar(source, group, content.size,
                filterVisible = filtersVisible, hasFilters = mode == HomeViewModel.Mode.CATEGORY && filters.isNotEmpty(),
                onToggleFilter = { filtersVisible = !filtersVisible }, onSite = { showSites = true },
                onInterface = { showInterfaces = true }, onPush = onOpenPush,
                onHistory = onOpenHistory, onFavorites = onOpenFavorites, onRefresh = { if (!preview) vm.refreshCurrent() },
                showSource = false)
        }
        if (blockShown("categories")) item(key = "primary-categories", span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(d.n("tagGapDp").dp), contentPadding = PaddingValues(vertical = d.n("tagShadowDp").dp/2)) {
                item { HomeCategoryPill("精选", mode == HomeViewModel.Mode.HOME, { if (!preview) vm.backToHome() }) }
                items(data?.classes.orEmpty().distinctBy { it.typeId }, key = { it.typeId }) { category ->
                    HomeCategoryPill(category.typeName, mode == HomeViewModel.Mode.CATEGORY && activeType == category.typeId,
                        onClick = { if (!preview) { filtersVisible = true; vm.openCategory(category.typeId, category.typeName, category.tag) } })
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
        // 板块横滑（仅首页模式）：按站点分类真实拉取，预览时用列表派生分组。
        val rawRails = if (mode == HomeViewModel.Mode.HOME) {
            sections.ifEmpty { if (preview) HomeRules.deriveSections(content) else emptyList() }
        } else emptyList()
        val rails = if (preview || !blockShown("rails")) {
            if (preview) rawRails else emptyList()
        } else {
            val byTitle = rawRails.associateBy { it.title }
            railLayout.applyDynamic(rawRails.map { it.title }).mapNotNull { byTitle[it] }
        }
        itemsIndexed(rails, key = { _, it -> "rail:" + it.typeId + ":" + it.title },
            span = { _, _ -> GridItemSpan(maxLineSpan) }, contentType = { _, _ -> "rail" }) { railIndex, section ->
            HomeSectionRail(section, openItem, index = railIndex,
                onOpenAll = if (section.typeId.isNotBlank() && !preview) {
                    { filtersVisible = true
                      vm.openCategory(section.typeId, section.title,
                          data?.classes?.firstOrNull { it.typeId == section.typeId }?.tag.orEmpty()) }
                } else null)
        }
        if (mode == HomeViewModel.Mode.HOME && content.isNotEmpty() && blockShown("featured"))
            item(key = "featured-header", span = { GridItemSpan(maxLineSpan) }) {
                NightShelfHeader(
                    index = rails.size,
                    title = "为你精选",
                    meta = "向下继续航行",
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        if (folderStack.isNotEmpty()) item(key = "folder-breadcrumb", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .72f))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .35f), RoundedCornerShape(14.dp))
                .padding(start = 6.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.backFolder() }) { Text("‹ 返回上级") }
                Text(folderStack.joinToString(" / ") { it.vodName },
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("文件夹", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
        val state = if (mode == HomeViewModel.Mode.CATEGORY || mode == HomeViewModel.Mode.FOLDER) page else home
        when (state) {
            is LoadState.Idle, is LoadState.Loading -> {
                // 骨架卡占位与真卡同构，不用大玻璃遮罩盖住网格（视频反馈）；
                // 旧内容已由 VM 切 Loading 清空，骨架即新分类的加载态。
                item(key = "loading-label", span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("正在加载片目…", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(columns * 3, key = { "skeleton:$it" }) { YzPosterSkeletonCard() }
            }
            is LoadState.Failure -> item(span = { GridItemSpan(maxLineSpan) }) { ErrorBlock(state.message, state.detail, { if (!preview) vm.refreshCurrent() }, Modifier.heightIn(min = 240.dp)) }
            is LoadState.Success<*> -> {
                if (content.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyBlock("暂时没有片目", "切换分类、调整筛选或刷新当前站点。", modifier = Modifier.height(240.dp), actionLabel = if (preview) "" else "刷新当前站点", onAction = if (preview) null else ({ vm.refreshCurrent() })) }
                itemsIndexed(content, key = { index, vod -> "vod:$index:${vod.vodId.ifBlank { vod.vodName }.take(96)}" },
                    span = { index, _ -> GridItemSpan(if (layout.cardStyle == "magazine" && index % 6 == 0) maxLineSpan else 1) },
                    contentType = { _, _ -> "poster" }) { index, vod ->
                    // 海报错落：非首列逐列下沉，像船队错位航行；编号牌只给前九张领航。
                    val magazineLead = layout.cardStyle == "magazine" && index % 6 == 0
                    val stagger = if (magazineLead || columns <= 1) 0.dp
                        else ((index % columns) * 9).dp
                    Box(Modifier.padding(top = stagger)) { // 不用 animateItem：退出/位移动画会让旧分类卡滞留叠在新内容与分类行上（视频实证）
                        if (d.active || layout.cardStyle in setOf("square", "overlay", "magazine")) {
                            StudioCard(vod, layout, magazineLead, Modifier) { openItem(vod) }
                        } else VodCard(vod, { openItem(vod) })
                        if (!magazineLead && index < 9) {
                            NightIndexBadge(index, Modifier.align(Alignment.TopStart).padding(6.dp))
                        }
                    }
                }
                if (more) item(span = { GridItemSpan(maxLineSpan) }) { LoadingBlock("正在加载下一页…", Modifier.height(72.dp)) }
                if (pagingError.isNotBlank()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(YzRadius.card))
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = .55f))
                            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Text(pagingError, color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { if (!preview) vm.loadMore() }) { Text("重试") }
                    }
                }
                if ((mode == HomeViewModel.Mode.CATEGORY || mode == HomeViewModel.Mode.FOLDER) && !hasMore && content.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        NightWake(Modifier.width(64.dp).height(9.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = .55f))
                        Text("已显示 ${content.size} 部",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
    }
    }
}

internal fun previewItemIndex(target: String, hasHero: Boolean, hasFilters: Boolean): Int {
    // 顺序：胶囊行(0) → Hero(有则1) → 快捷入口 → 分类 → 筛选 → 内容。
    val source = if (hasHero) 2 else 1
    val tags = source + 1
    return when (target) {
        "cards" -> tags + if (hasFilters) 2 else 1
        "tags" -> tags
        "filters" -> tags + 1
        "source" -> source
        else -> 0
    }
}

/** 首页大字按本地时间动态问候，跨时段每分钟自动刷新，各主题一致。 */
internal fun timeGreeting(hour: Int): String = when (hour) {
    in 0..4 -> "深夜看什么"
    in 5..7 -> "清晨看什么"
    in 8..10 -> "早上看什么"
    11 -> "上午看什么"
    in 12..13 -> "中午看什么"
    in 14..16 -> "下午看什么"
    in 17..18 -> "傍晚看什么"
    in 19..22 -> "今夜看什么"
    else -> "夜里看什么"
}

@Composable
internal fun rememberTimeGreeting(): String {
    var hour by remember {
        mutableIntStateOf(java.util.Calendar.getInstance()
            .get(java.util.Calendar.HOUR_OF_DAY))
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            hour = java.util.Calendar.getInstance()
                .get(java.util.Calendar.HOUR_OF_DAY)
        }
    }
    return timeGreeting(hour)
}

/** 顶部字样随时间成套变更（主题名保留夜航，显示字样动态）。 */
internal fun timeKicker(hour: Int): String = "YINGZHOU · " + when (hour) {
    in 0..4 -> "子夜航"
    in 5..7 -> "晨航"
    in 8..10 -> "早航"
    11 -> "昼航"
    in 12..13 -> "午航"
    in 14..16 -> "昼航"
    in 17..18 -> "暮航"
    in 19..22 -> "夜航"
    else -> "夜航"
}

@Composable
internal fun rememberTimeKicker(): String {
    var hour by remember {
        mutableIntStateOf(java.util.Calendar.getInstance()
            .get(java.util.Calendar.HOUR_OF_DAY))
    }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            hour = java.util.Calendar.getInstance()
                .get(java.util.Calendar.HOUR_OF_DAY)
        }
    }
    return timeKicker(hour)
}
