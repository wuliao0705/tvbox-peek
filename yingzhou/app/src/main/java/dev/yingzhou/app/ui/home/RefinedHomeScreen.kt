package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.ui.*

/**
 * 首页骨架（大升级 32，布局级重排不是换材质）：
 * 通栏大图主打（站源胶囊压图上沿、问候并入眉题）→ 分类轨吸顶
 * （搜索+船舱菜单恒右）→ 筛选 → 多卡形货架 →
 * 为你精选网格。旧骨架的头卡、七键快捷行、滑后吸顶小条、三层
 * 氛围渐变全部删除：首屏先见片目，工具收进船舱菜单一处。
 * 站源/接口/推送/刷新/收藏/历史/筛选入口与旧版一一对应不丢。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(onOpenDetail: (Vod) -> Unit, onOpenSettings: () -> Unit,
    onOpenSearch: () -> Unit = {}, onOpenPush: () -> Unit = {},
    onOpenHistory: () -> Unit = {}, onOpenFavorites: () -> Unit = {},
    onOpenCustom: () -> Unit = {}, reloadKey: Int = 0, vm: HomeViewModel = viewModel(),
    onOpenPlugin: (dev.yingzhou.app.plugin.PluginSlotEntry) -> Unit = {},
    onOpenPluginCenter: () -> Unit = {},
    previewLayout: HomeLayoutSpec? = null, previewFocus: String? = null) {
    val preview = previewLayout != null
    val home by vm.home.collectAsStateWithLifecycle()
    val page by vm.page.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val activeType by vm.activeTypeId.collectAsStateWithLifecycle()
    val filters by vm.filters.collectAsStateWithLifecycle()
    val chosen by vm.selectedFilters.collectAsStateWithLifecycle()
    val more by vm.loadingMore.collectAsStateWithLifecycle()
    val hasMore by vm.hasMore.collectAsStateWithLifecycle()
    val banners by vm.banners.collectAsStateWithLifecycle()
    val sections by vm.sections.collectAsStateWithLifecycle()
    val pagingError by vm.pagingError.collectAsStateWithLifecycle()
    val folderStack by vm.folderStack.collectAsStateWithLifecycle()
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
    val stored by themeStore.state.collectAsStateWithLifecycle()
    val layout = previewLayout ?: stored
    val subscriptions = AppGraph.content.subscriptions
    val configState by subscriptions.state.collectAsStateWithLifecycle()
    val local = AppGraph.content.local
    val localState by local.state.collectAsStateWithLifecycle()
    val activeGroup = configState.configs.firstOrNull { it.id == configState.selectedConfigId }
    val site = AppGraph.content.selectedSite()
    val source = if (activeGroup != null && site == null) "选择站源" else site?.name?.takeIf { it.isNotBlank() }
        ?: localState.entries.firstOrNull { it.path == AppGraph.settings.activeSourcePath }?.name?.takeIf { it.isNotBlank() }
        ?: dev.yingzhou.app.data.FriendlySourceName.of(AppGraph.settings.activeSourcePath,
                if (AppGraph.settings.hasCms) "CMS 接口" else "选择站源")
    val group = activeGroup?.label ?: localState.groupName
    val librarySourceId = remember(source, group) {
        runCatching { AppGraph.library.currentSourceId() }.getOrDefault("")
    }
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
    // 性能审计 P0-3：预取 18→6 张，只热首屏海报，不与滚动解码抢帧。
    if (!preview) LaunchedEffect(content) { dev.yingzhou.app.ui.imaging.CoverUrl.prefetch(context, content.take(6).map { it.vodPic }) }
    val homeBlocks = remember { sectionStore.read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_HOME) }
    val railLayout = remember { sectionStore.read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_HOME_RAILS) }
    fun blockShown(key: String) = preview || key !in homeBlocks.hidden
    // 切分类/筛选加载中轮播整段收起：旧横幅已在 VM 清空，不留转圈大盒遮挡分类轨，
    // 新横幅到达再展开；首页首载同理不占位，此时顶部只留站源细条。
    val heroShown = blockShown("hero") && layout.heroStyle != "none" && (banners.isNotEmpty() || preview)
    val categoriesShown = blockShown("categories")
    val cabinShown = blockShown("toolbar")
    // 路5 插件首页卡宿主位：无启用插件声明 home_card 时为空，首页零变化。
    val pluginHomeEntries =
        dev.yingzhou.app.ui.plugin.rememberPluginSlotEntries("home_card")
    val filtersShown = mode == HomeViewModel.Mode.CATEGORY && filters.isNotEmpty() && filtersVisible
    val hasFilters = mode == HomeViewModel.Mode.CATEGORY && filters.isNotEmpty()
    // 优化48：首页继续观看区块整块移除；历史入口保留在船舱菜单与片库。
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
    // 优化55：超宽屏内容收进 1240dp 居中（货架/网格/分类轨同边距），
    // 大图与吸顶轨仍出血通栏、内部按同一边距对齐，不再整宽拉伸。
    val viewportWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    val pageInset = dev.yingzhou.app.ui.medialist.ShelfLayoutRules.sidePaddingDp(
        viewportWidthDp, d.n("pageInsetDp").toInt(),
        dev.yingzhou.app.ui.medialist.ShelfLayoutRules.GRID_MAX_WIDTH_DP,
    ).dp
    // 大图高度按屏高占比钳制：主题高度与 46% 屏高取小，保证首屏内
    // 见分类轨与货架标题；用户调小轮播高度仍按其设置。
    val screenHeightDp = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val heroHeightDp = minOf(layout.heroHeightDp, (screenHeightDp * 46 / 100).coerceAtLeast(300))
    val eyebrow = rememberTimeKicker() + " · " + rememberTimeGreeting()
    // 性能审计 P0-2：首页自带三层氛围渐变+光晕+光带已删，根表面
    // PageAppearanceSurface 的氛围底只付一次费，不再叠三层过绘制。
    // 优化55：列数统一走视口函数——旧版仅主题 detail 激活时才用
    // wideColumns，默认主题横屏恒 3 列大卡；现默认也横屏增列，
    // 竖屏保持用户选的列数，列表恒 1 列。
    val columns = layout.columnsForViewport(viewportWidthDp.toFloat())
    val homeOffline = dev.yingzhou.app.ui.rememberNetworkNotice() != null
    LazyVerticalGrid(columns = GridCells.Fixed(columns), state = grid,
        // safeDrawing 顶/底 inset 避让状态栏、挖孔与系统手势区。
        modifier = Modifier.fillMaxSize().then(if (preview) Modifier else Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))),
        contentPadding = PaddingValues(start = pageInset, end = pageInset, bottom = 22.dp + LocalBottomBarClearance.current),
        horizontalArrangement = Arrangement.spacedBy(d.n("columnGapDp").dp), verticalArrangement = Arrangement.spacedBy(d.n("rowGapDp").dp)) {
        if (!preview && homeOffline)
            item(key = "offline-banner", span = { GridItemSpan(maxLineSpan) }) {
                dev.yingzhou.app.ui.YzOfflineBanner()
            }
        // 首屏主打：通栏大图置顶（出血到屏幕两边），站源胶囊压图上沿；
        // 分类轨被用户隐藏时搜索/船舱改压大图右上，保证入口不丢。
        // 无大图（无轮播/加载中）时退化为站源细条，骨架顺序不变。
        item(key = "hero-stage", span = { GridItemSpan(maxLineSpan) }) {
            if (heroShown) {
                Box(Modifier.bleedHorizontal(pageInset)) {
                    if (banners.isNotEmpty()) {
                        if (layout.heroStyle == "cinema") HomeCinemaHero(
                            banners, layout, openItem,
                            eyebrow = eyebrow, heightDp = heroHeightDp,
                            interactive = !preview, sourceId = librarySourceId,
                        )
                        else Column {
                            // 非 cinema 轮播（用户显式选的竖版/叠层等）海报
                            // 顶部是内容，站源行置于轮播上方不压图。
                            Spacer(Modifier.height(56.dp))
                            HomePosterCarousel(banners, openItem, layout)
                        }
                    } else Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator() }
                    Row(
                        Modifier.align(Alignment.TopStart).fillMaxWidth()
                            .padding(start = pageInset, end = pageInset, top = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HomeSiteCapsule(source, group, onClick = { if (!preview) showSites = true },
                            modifier = Modifier.widthIn(max = 280.dp))
                        if (!categoriesShown) {
                            Spacer(Modifier.weight(1f))
                            HomeSearchCircle(onClick = onOpenSearch)
                            if (cabinShown) HomeCabinButton(
                                source, group, filtersVisible, hasFilters,
                                onToggleFilter = { filtersVisible = !filtersVisible },
                                onSite = { showSites = true },
                                onInterface = { showInterfaces = true },
                                onPush = onOpenPush, onHistory = onOpenHistory,
                                onFavorites = onOpenFavorites,
                                onRefresh = { if (!preview) vm.refreshCurrent() },
                                onPluginCenter = onOpenPluginCenter,
                                enabled = !preview,
                            )
                        }
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HomeSiteCapsule(source, group, onClick = { if (!preview) showSites = true },
                        modifier = Modifier.weight(1f))
                    // 分类轨吸顶时搜索/船舱在轨右端，细条不重复放一排。
                    if (!categoriesShown) HomeSearchCircle(onClick = onOpenSearch)
                    if (!categoriesShown && cabinShown) HomeCabinButton(
                        source, group, filtersVisible, hasFilters,
                        onToggleFilter = { filtersVisible = !filtersVisible },
                        onSite = { showSites = true },
                        onInterface = { showInterfaces = true },
                        onPush = onOpenPush, onHistory = onOpenHistory,
                        onFavorites = onOpenFavorites,
                        onRefresh = { if (!preview) vm.refreshCurrent() },
                                onPluginCenter = onOpenPluginCenter,
                        enabled = !preview,
                    )
                }
            }
        }
        // 分类轨吸顶：滑到深处分类/搜索/船舱恒在顶部（旧吸顶小条与
        // 七键快捷行就此合并删除）。实色底遮挡下滚内容，避免半透明
        // 合成过绘制；出血通栏，内容按页面边距对齐。
        if (categoriesShown) stickyHeader(key = "category-rail") {
            Row(
                Modifier.bleedHorizontal(pageInset)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(start = pageInset, end = pageInset, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LazyRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(d.n("tagGapDp").dp),
                    contentPadding = PaddingValues(vertical = d.n("tagShadowDp").dp / 2),
                ) {
                    item(key = "category-home") {
                        val onHome = remember(vm, preview) { { if (!preview) vm.backToHome() } }
                        HomeCategoryPill("精选", mode == HomeViewModel.Mode.HOME, onHome)
                    }
                    items(homeClasses, key = { it.typeId }) { category ->
                        val onCategory = remember(category.typeId, category.typeName, category.tag, preview) {
                            {
                                if (!preview) {
                                    filtersVisible = true
                                    vm.openCategory(category.typeId, category.typeName, category.tag)
                                }
                            }
                        }
                        HomeCategoryPill(
                            category.typeName,
                            mode == HomeViewModel.Mode.CATEGORY && activeType == category.typeId,
                            onClick = onCategory,
                        )
                    }
                }
                HomeSearchCircle(onClick = onOpenSearch)
                if (cabinShown) HomeCabinButton(
                    source, group, filtersVisible, hasFilters,
                    onToggleFilter = { filtersVisible = !filtersVisible },
                    onSite = { showSites = true },
                    onInterface = { showInterfaces = true },
                    onPush = onOpenPush, onHistory = onOpenHistory,
                    onFavorites = onOpenFavorites,
                    onRefresh = { if (!preview) vm.refreshCurrent() },
                    onPluginCenter = onOpenPluginCenter,
                    enabled = !preview,
                )
            }
        }
        if (filtersShown)
            item(key = "secondary-dimensions", span = { GridItemSpan(maxLineSpan) }) {
                // Context identity resets only the inner viewport; selected tokens remain owned by the VM.
                key(activeType, site?.id, activeGroup?.id) {
                    HomeThemeFilters(filters, chosen, { k, v -> if (!preview) vm.setFilter(k, v) }, { if (!preview) vm.clearFilters() }, layout.filterStyle)
                }
            }
        if (!preview && mode == HomeViewModel.Mode.HOME && pluginHomeEntries.isNotEmpty())
            item(key = "plugin-home-cards", span = { GridItemSpan(maxLineSpan) }) {
                dev.yingzhou.app.ui.plugin.PluginHomeCards(pluginHomeEntries, onOpenPlugin)
            }
        // 扩展点：插件首页货架（home_shelf），无启用插件声明时零渲染；
        // 玩功能插件挂货架长出来，启停即时增删（注册表版本流）。
        if (!preview && mode == HomeViewModel.Mode.HOME)
            item(key = "plugin-home-shelves", span = { GridItemSpan(maxLineSpan) }) {
                dev.yingzhou.app.ui.plugin.PluginHomeShelves()
            }
        // 板块横滑（仅首页模式）：rails 已在上方 remember 计算；
        // 卡形按序号轮换，货架头编号从 01 起。
        itemsIndexed(rails, key = { _, it -> "rail:" + it.typeId + ":" + it.title },
            span = { _, _ -> GridItemSpan(maxLineSpan) }, contentType = { _, _ -> "rail" }) { railIndex, section ->
            val onOpenAll: (() -> Unit)? = remember(section.typeId, section.title, preview) {
                if (section.typeId.isNotBlank() && !preview) {
                    {
                        filtersVisible = true
                        vm.openCategory(section.typeId, section.title,
                            data?.classes?.firstOrNull { it.typeId == section.typeId }?.tag.orEmpty())
                    }
                } else null
            }
            HomeSectionRail(section, openItem,
                index = railIndex,
                onOpenAll = onOpenAll)
        }
        // 优化55 分类页标题层级：旧版进分类只有吸顶轨选中胶囊，
        // 内容区无标题无计数，深滑后不知身在哪个分类。补货架头
        // （分类名+真实已加载数），与首页货架同一语言；文件夹页
        // 已有面包屑不重复摆。
        if (mode == HomeViewModel.Mode.CATEGORY)
            item(key = "category-header", span = { GridItemSpan(maxLineSpan) }) {
                NightShelfHeader(
                    index = 0,
                    title = homeClasses.firstOrNull { it.typeId == activeType }
                        ?.typeName?.ifBlank { "分类" } ?: "分类",
                    meta = dev.yingzhou.app.ui.medialist.ShelfLayoutRules
                        .categoryMeta(content.size, hasMore),
                    modifier = Modifier.padding(
                        top = dev.yingzhou.app.ui.medialist.ShelfLayoutRules.SHELF_TOP_GAP_DP.dp,
                        bottom = 2.dp),
                )
            }
        if (mode == HomeViewModel.Mode.HOME && content.isNotEmpty() && blockShown("featured"))
            item(key = "featured-header", span = { GridItemSpan(maxLineSpan) }) {
                NightShelfHeader(
                    index = rails.size,
                    title = "为你精选",
                    meta = "向下继续航行",
                    // 货架间距大于卡行距：与上方货架拉开层级。
                    modifier = Modifier.padding(
                        top = dev.yingzhou.app.ui.medialist.ShelfLayoutRules.SHELF_TOP_GAP_DP.dp),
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
                else UiErrorBlock(
                        dev.yingzhou.app.diagnostics.UiErrors.fromMessage(
                            state.message, state.detail, scope = "home",
                            fallbackTitle = "片目没加载出来"),
                        onPrimary = { if (!preview) vm.refreshCurrent() },
                        secondaryLabel = "检查接口", onSecondary = onOpenSettings,
                        modifier = Modifier.heightIn(min = 240.dp))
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
                    // 海报错落：非首列逐列下沉，像船队错位航行。
                    // 旧前九张编号牌已删：名次语言只留榜单货架，网格不再叠牌。
                    val magazineLead = layout.cardStyle == "magazine" && index % 6 == 0
                    val stagger = if (magazineLead || columns <= 1) 0.dp
                        else ((index % columns) * 9).dp
                    val onClick = remember(vod) { { openItem(vod) } }
                    Box(Modifier.padding(top = stagger)) { // 不用 animateItem：退出/位移动画会让旧分类卡滞留叠在新内容与分类行上（视频实证）
                        if (d.active || layout.cardStyle in setOf("square", "overlay", "magazine")) {
                            StudioCard(vod, layout, magazineLead, Modifier, onClick)
                        } else VodCard(vod, onClick)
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

/**
 * 通栏出血：把网格项向左右各扩一个页面边距，抵消 contentPadding，
 * 大图与吸顶分类轨贴屏幕两边；内部内容自行按边距内收对齐。
 */
private fun Modifier.bleedHorizontal(inset: Dp): Modifier = layout { measurable, constraints ->
    val extra = (inset * 2).roundToPx()
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(
        constraints.copy(minWidth = width, maxWidth = width)
    )
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-extra / 2, 0)
    }
}

internal fun previewItemIndex(target: String, hasHero: Boolean, hasFilters: Boolean): Int {
    // 新骨架顺序：大图/站源细条(0) → 吸顶分类轨(1) → 筛选 → 货架 → 网格。
    // 预览恒显分类轨；hasHero 只区分大图与细条，两者同为第 0 项。
    return when (target) {
        "tags" -> 1
        "filters" -> 2
        "cards" -> 2 + if (hasFilters) 1 else 0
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
