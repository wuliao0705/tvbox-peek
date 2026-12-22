package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
    // 优化17：openItem 稳定化。此前每次重组新建 lambda，轮播/货架/海报卡
    // 全部因参数不稳定无法跳过重组；rememberUpdatedState 保最新回调。
    val latestOnOpenDetail by rememberUpdatedState(onOpenDetail)
    val openItem: (Vod) -> Unit = remember(vm, preview) { { vod ->
        if (!preview && vod.isFolder) vm.openFolder(vod) else latestOnOpenDetail(vod)
    } }
    if (!preview) BackHandler(enabled = folderStack.isNotEmpty()) { vm.backFolder() }
    // 22轮37：分类模式下系统返回先回精选首页，不直接退 App（与文件夹
    // 返回同分层；文件夹层在上时其 BackHandler 后注册优先）。
    if (!preview) BackHandler(
        enabled = mode == HomeViewModel.Mode.CATEGORY && folderStack.isEmpty()
    ) { vm.backToHome() }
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
    // 优化17：货架排序/分类去重/海报 key 只在数据变时算。此前写在
    // LazyGrid 内容 lambda 里，每次重组（任一状态发射）全量重算，
    // 且海报 key 带 index，列表一变全部卡失去身份、图片重走一遍。
    val rails = remember(mode, sections, preview, content, homeBlocks, railLayout) {
        val rawRails = if (mode == HomeViewModel.Mode.HOME) {
            sections.ifEmpty { if (preview) HomeRules.deriveSections(content) else emptyList() }
        } else emptyList()
        if (preview || "rails" in homeBlocks.hidden) {
            if (preview) rawRails else emptyList()
        } else {
            val byTitle = rawRails.associateBy { it.title }
            railLayout.applyDynamic(rawRails.map { it.title }).mapNotNull { byTitle[it] }
        }
    }
    val homeClasses = remember(data?.classes) { data?.classes.orEmpty().distinctBy { it.typeId } }
    val posterKeys = remember(content) { homePosterKeys(content) }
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
    val homeOffline = dev.yingzhou.app.ui.rememberNetworkNotice() != null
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
            // 优化15 首页头卡瘦身：问候行（22sp）+ 搜索同行，站源胶囊整宽一行，
            // 约 156dp→约 118dp，首屏多给轮播与内容；滑离后顶部吸顶小条接管
            // 站源/搜索（见下方 overlay），与快捷行搜索同一入口不打架。
            Column(
                Modifier.fillMaxWidth().padding(top = 8.dp)
                    .shadow(8.dp, NightSailPanelShape, clip = false,
                        ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .16f),
                        spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .12f))
                    .clip(NightSailPanelShape)
                    .background(Brush.linearGradient(listOf(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .72f),
                        MaterialTheme.colorScheme.surfaceContainer.copy(alpha = .42f))))
                    .border(1.dp, Brush.linearGradient(listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = .32f),
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = .18f),
                        MaterialTheme.colorScheme.tertiary.copy(alpha = .24f))), NightSailPanelShape)
                    .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        NightMasthead(kicker = rememberTimeKicker(), title = rememberTimeGreeting(), titleSize = 22)
                    }
                    Spacer(Modifier.width(10.dp))
                    HomeSearchCircle(onClick = onOpenSearch)
                }
                HomeSiteCapsule(source, group, onClick = { showSites = true },
                    modifier = Modifier.fillMaxWidth())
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
                onSearch = onOpenSearch,
                showSource = false)
        }
        if (blockShown("categories")) item(key = "primary-categories", span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(d.n("tagGapDp").dp), contentPadding = PaddingValues(vertical = d.n("tagShadowDp").dp/2)) {
                item { HomeCategoryPill("精选", mode == HomeViewModel.Mode.HOME, { if (!preview) vm.backToHome() }) }
                items(homeClasses, key = { it.typeId }) { category ->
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
        // 板块横滑（仅首页模式）：rails 已在上方 remember 计算。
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
            is LoadState.Failure -> item(span = { GridItemSpan(maxLineSpan) }) {
                // 优化27-A 首次使用：一个接口都没配时失败不是故障，刷新多少次
                // 都还是空——主行动直接给「添加接口」，不让新用户原地打转。
                if (dev.yingzhou.app.ui.JourneyRules.homeEmptyAction(
                        configState.configs.size, localState.entries.size,
                        AppGraph.settings.hasCms, AppGraph.settings.hasSource, preview,
                    ) == dev.yingzhou.app.ui.JourneyRules.HomeEmptyAction.ADD_INTERFACE
                ) EmptyBlock("先添加一个接口", "映舟不内置片源：添加网络接口，或导入手机里的 py/js 文件后，首页就会有片目。",
                    modifier = Modifier.heightIn(min = 240.dp),
                    actionLabel = "添加接口", onAction = onOpenSettings)
                else ErrorBlock(state.message, state.detail, { if (!preview) vm.refreshCurrent() }, Modifier.heightIn(min = 240.dp))
            }
            is LoadState.Success<*> -> {
                if (content.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    val emptyAction = dev.yingzhou.app.ui.JourneyRules.homeEmptyAction(
                        configState.configs.size, localState.entries.size,
                        AppGraph.settings.hasCms, AppGraph.settings.hasSource, preview)
                    if (emptyAction == dev.yingzhou.app.ui.JourneyRules.HomeEmptyAction.ADD_INTERFACE)
                        EmptyBlock("先添加一个接口", "映舟不内置片源：添加网络接口，或导入手机里的 py/js 文件后，首页就会有片目。",
                            modifier = Modifier.height(240.dp),
                            actionLabel = "添加接口", onAction = onOpenSettings)
                    else EmptyBlock("暂时没有片目", "切换分类、调整筛选或刷新当前站点。", modifier = Modifier.height(240.dp), actionLabel = if (preview) "" else "刷新当前站点", onAction = if (preview) null else ({ vm.refreshCurrent() }))
                }
                itemsIndexed(content, key = { index, _ -> posterKeys[index] },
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
    // 优化15 收缩吸顶小条：头卡滑离后顶部只留站源+搜索一条（约 52dp），
    // 回顶自动收起；预览模式不显示。站源点按切换、搜索同快捷行入口。
    val homeScrolled by remember {
        derivedStateOf {
            grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 90
        }
    }
    AnimatedVisibility(
        visible = !preview && homeScrolled,
        modifier = Modifier.align(Alignment.TopCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(start = d.n("pageInsetDp").dp, end = d.n("pageInsetDp").dp, top = 6.dp),
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .shadow(8.dp, YzShape.prowCard, clip = false,
                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = .18f),
                    spotColor = MaterialTheme.colorScheme.primary.copy(alpha = .14f))
                .clip(YzShape.prowCard)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .40f),
                    YzShape.prowCard)
                .padding(start = 12.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            YzWakeMark(height = 16.dp)
            Text(source, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { showSites = true }
                    .padding(horizontal = 6.dp, vertical = 10.dp))
            HomeSearchCircle(onClick = onOpenSearch)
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

/**
 * 首页海报稳定 key（优化17，纯函数可单测）：以 vodId（空则片名）为身份，
 * 重复条目按出现次序加后缀去重。不带 index——分页追加/列表微调时
 * 已上屏卡保留身份与图片状态，不整墙重组重解码。
 */
internal fun homePosterKeys(content: List<Vod>): List<String> {
    val seen = HashMap<String, Int>()
    return content.map { vod ->
        val base = "vod:" + vod.vodId.ifBlank { vod.vodName }.take(96)
        val count = seen.getOrDefault(base, 0)
        seen[base] = count + 1
        if (count == 0) base else "$base#$count"
    }
}
