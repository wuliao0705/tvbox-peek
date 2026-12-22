package dev.yingzhou.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.*
import dev.yingzhou.app.push.PushPlayback
import dev.yingzhou.app.ui.home.*
import dev.yingzhou.app.ui.player.PlayerScreen
import dev.yingzhou.app.ui.detail.DetailScreen
import dev.yingzhou.app.ui.folder.FolderScreen
import dev.yingzhou.app.ui.library.*
import dev.yingzhou.app.ui.settings.*
import dev.yingzhou.app.ui.push.PushPlaySheet
import dev.yingzhou.app.ui.appearance.*
import dev.yingzhou.app.ui.live.LiveScreen
import dev.yingzhou.app.ui.telegram.TelegramScreen
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.reader.ReadingHubViewModel
import dev.yingzhou.app.ui.player.SearchPlaybackTarget
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import dev.yingzhou.app.reader.ReadingSourceClassifier

private enum class RootTab(val key: String) {
    HOME("home"), DRAMA("drama"), LIVE("live"), READING("reading"),
    MUSIC("music"), SETTINGS("settings");
    // 直播是专门区块且根页保留底栏；短剧/阅读/音乐有自己的底栏/迷你条，
    // 进入后不叠根底栏（音乐口径不变）。
    val hasRootBar get() = this == HOME || this == LIVE ||
        this == SETTINGS
}
private sealed interface UiRoute {
    /** 影片详情（豆瓣式介绍+选集）：点影片先进这里，点选集才进 Player。 */
    data class Detail(val id: String, val target: SourceSearchResult? = null) : UiRoute
    /** 文件夹型条目（vod_tag=folder）：带条目快照开列表页，跨源时带 origin。 */
    data class Folder(val vod: Vod, val target: SourceSearchResult? = null) : UiRoute
    data class Player(val id: String, val group: Int = -1, val episode: Int = -1) : UiRoute
    data class Interfaces(val urlDraft: String? = null) : UiRoute
    data object Custom : UiRoute
    data object Search : UiRoute
    data object SearchResults : UiRoute
    /** 榜单墙内页：发现区块已删，仅搜索页货架标题点开，返回回搜索页。 */
    data object Discover : UiRoute
    data object Logs : UiRoute
    data object HomeTheme : UiRoute
    data object PlaybackSettings : UiRoute
    data object CloudPan : UiRoute
    data object Telegram : UiRoute
    data object Plugins : UiRoute
    data class Library(val tab: LibraryTab) : UiRoute
}

/** Routes own their view-model lifetime; a popped player never finishes resolving in the background. */
@Composable
fun RefinedNavHost() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(RootTab.HOME) }
    var route by remember { mutableStateOf<UiRoute?>(null) }
    var stack by remember { mutableStateOf(emptyList<UiRoute>()) }
    // 页面转场方向（YzPageTransition）：push/pop/切页签在动作发生时定方向，
    // 新页挂载时按此入场；冷启动首屏未交互不播，启动感知优先。
    var navMotion by remember { mutableStateOf(YzNavMotion.FADE_THROUGH) }
    var navInteracted by remember { mutableStateOf(false) }
    var showPush by remember { mutableStateOf(false) }
    var showSites by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var perfTabToken by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf("") }
    var beforeManage by remember { mutableStateOf(AppGraph.settings.sourceFingerprint()) }
    var sourceBeforeManage by remember { mutableStateOf(AppGraph.library.currentSourceId()) }
    val holder = rememberSaveableStateHolder()
    // Keep the home ViewModel alive without painting Home beneath other destinations.
    val homeVm: HomeViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val readingVm: ReadingHubViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val searchVm: SearchViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "global-search")
    // 音乐专区仓库与播放器活在根导航层：切页不中断播放，迷你条全局可见。
    val musicRepository = remember(context) { dev.yingzhou.app.music.MusicRepository(context) }
    val musicPlayer = remember(context) {
        dev.yingzhou.app.music.MusicPlayer(context, musicRepository)
    }
    val local = AppGraph.content.local
    // 根 collect 收窄（2026-12-23 卡顿审计 P1-1）：导航根只用得到
    // 自定义源条数与 hiddenNav，投影 + distinct 后无关发射（接口状态、
    // 壁纸/字号等外观字段）不再整树重组。initial 取当前值，首帧不闪。
    val customSourceCount by remember(local) {
        local.state.map { it.entries.size }.distinctUntilChanged()
    }.collectAsState(initial = local.state.value.entries.size)
    val navigationStyle = LocalThemeNavigation.current
    val appearanceStore = remember(context) { AppearanceStore.get(context) }
    val hiddenNav by remember(appearanceStore) {
        appearanceStore.state.map { it.hiddenNav }.distinctUntilChanged()
    }.collectAsState(initial = appearanceStore.state.value.hiddenNav)
    // 正在看的根页被隐藏时回到首页，避免无入口的孤岛页面。
    // route 一并作 key：在子页里隐藏当前根页后返回，pop 回根页也要触发，
    // 否则停在已隐藏页签上、底栏选中位与实际页面不一致。
    LaunchedEffect(hiddenNav, route) {
        if (route == null && tab.key !in NavTabs.visible(hiddenNav)) tab = RootTab.HOME
    }
    // 15 打点：切底栏→新页首帧（组合完成近似）。保活评估：各根页
    // SaveableStateProvider 保状态，整页保活会让音乐/短剧/阅读多播放器
    // 常驻内存，不做全保活；以打点数据决定是否单页保活。
    LaunchedEffect(tab) {
        dev.yingzhou.app.diagnostics.PerfTrace.end("tab-switch", perfTabToken, "底栏组合完成", tab.key)
    }
    val push: (UiRoute) -> Unit = { next ->
        if (next == UiRoute.Search && route != UiRoute.Search && route != UiRoute.SearchResults) searchVm.beginSession()
        if (next is UiRoute.Interfaces || next is UiRoute.Custom) {
            beforeManage = AppGraph.settings.sourceFingerprint()
            sourceBeforeManage = AppGraph.library.currentSourceId()
        }
        // 文件夹路由按稳定身份去重：同一文件夹连点不重复压栈，
        // 不依赖整张 Vod/target 快照的 data class 相等性。
        val currentRoute = route
        val sameFolder = currentRoute is UiRoute.Folder && next is UiRoute.Folder &&
            currentRoute.vod.vodId == next.vod.vodId &&
            currentRoute.target?.origin?.sourceId == next.target?.origin?.sourceId
        if (route != next && !sameFolder) {
            navMotion = YzNavMotion.PUSH; navInteracted = true
            route?.let { stack = stack + it }; route = next
        }
    }
    val pop: () -> Unit = {
        navMotion = YzNavMotion.POP; navInteracted = true
        if (route == UiRoute.SearchResults) searchVm.leaveResults()
        if (route == UiRoute.Search) searchVm.cancelSearch()
        if (AppGraph.settings.sourceFingerprint() != beforeManage && (route is UiRoute.Interfaces || route is UiRoute.Custom)) reload++
        route = stack.lastOrNull(); stack = stack.dropLast(if (stack.isEmpty()) 0 else 1)
    }
    // 卡片点击统一分发（全部入口共用）：folder 进文件夹列表页，普通条目进详情。
    // 判断只认协议 vod_tag（FolderRules），各入口不许各写一份。
    val openVod: (Vod, SourceSearchResult?) -> Unit = { vod, target ->
        if (FolderRules.openTarget(vod) == FolderRules.OpenTarget.FOLDER) {
            push(UiRoute.Folder(vod, target))
        } else {
            push(UiRoute.Detail(vod.vodId, target))
        }
    }
    // 从设置/首页打开被隐藏的区块：先恢复显示（双写旧存储）再切过去，不留孤岛。
    // 阅读区块 = 阅读 Archive 整套嵌入（:archive，GPL-3.0）：点阅读直接启动
    // Archive 自己的 MainActivity（书架/发现/订阅/我的全套原页面，singleTask），
    // 返回键退出回映舟；旧映舟阅读页代码暂保留不删，但不再从底栏/专区入口进入。
    val openArchiveReading: () -> Unit = {
        // 配色单源：进阅读前把映舟活动主题日/夜两套色整套投影到
        // Archive prefs（只投 themeMode 会与旧主题色残留日夜混搭）。
        runCatching {
            dev.yingzhou.app.reader.ArchiveThemeProjection.apply(context)
        }
        // 首启空源兜底：进阅读前确保默认书源已导入 Archive（已导入时仅读标记，
        // 立即返回；未导入在 IO 线程导入完再打开，避免发现页空源）。
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    dev.yingzhou.app.reader.ArchiveDefaultSources.ensureImported(context)
                }
            }
            // 阅读本体启动失败要有反馈，不能在协程里静默崩掉/无反应。
            runCatching {
                context.startActivity(
                    android.content.Intent(context, io.legado.app.ui.main.MainActivity::class.java)
                )
            }.onFailure { error = "阅读专区打开失败，请重试；还不行可重启映舟后再进" }
        }
    }
    val openZone: (RootTab) -> Unit = { zone ->
        AppearanceStore.get(context).update { it.copy(hiddenNav = it.hiddenNav - zone.key) }
        dev.yingzhou.app.convenience.ZoneVisibilityStore(context).setVisible(zone.key, true)
        if (zone == RootTab.READING) {
            openArchiveReading()
        } else {
            navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true
            route = null; stack = emptyList(); tab = zone
        }
    }
    val selectSites: (String) -> Unit = { id -> AppGraph.content.subscriptions.selectConfig(id); showSites = true }
    val openPlayback by PlaybackNavigation.open.collectAsState()
    LaunchedEffect(openPlayback) {
        openPlayback?.let { item -> push(UiRoute.Player(item.vodId, item.groupIndex, item.episodeIndex)); PlaybackNavigation.consumed() }
    }
    LaunchedEffect(Unit) { AppGraph.content.awaitReady() }
    val openRecorded: (String, String, Boolean) -> Unit = { sourceId, vodId, resume ->
        scope.launch {
            try {
                if (sourceId.startsWith("tg:")) {
                    val history = AppGraph.library.findHistory(sourceId, vodId)
                    dev.yingzhou.app.telegram.TgPlayback.restore(context, sourceId, vodId,
                        if (resume) history?.positionMs ?: 0 else 0)
                } else if (sourceId.startsWith("push:")) {
                    val history = AppGraph.library.findHistory(sourceId, vodId)
                    PushPlayback.restore(context, sourceId, if (resume) history?.positionMs ?: 0 else 0)
                } else {
                    restoreBrowsingSource(sourceId); reload++
                    // 收藏/历史里的文件夹（主播/播单）点开回文件夹列表，
                    // 「继续播放」对文件夹无意义，同样进列表选片。
                    val recorded = AppGraph.library.findHistory(sourceId, vodId)
                        ?.takeIf { FolderRules.isFolderTag(it.vodTag) }
                        ?.let { Vod(vodId = it.vodId, vodName = it.vodName, vodPic = it.vodPic,
                            vodRemarks = it.vodRemarks, typeName = it.typeName, vodTag = it.vodTag) }
                        ?: AppGraph.library.favorites()
                            .firstOrNull { it.sourceId == sourceId && it.vodId == vodId }
                            ?.takeIf { FolderRules.isFolderTag(it.vodTag) }
                            ?.let { Vod(vodId = it.vodId, vodName = it.vodName, vodPic = it.vodPic,
                                vodRemarks = it.vodRemarks, typeName = it.typeName, vodTag = it.vodTag) }
                    if (recorded != null) {
                        push(UiRoute.Folder(recorded))
                    } else {
                        // 收藏/历史点开先进详情选集；「继续播放」才直达播放器续播。
                        push(if (resume) UiRoute.Player(vodId) else UiRoute.Detail(vodId))
                    }
                }
            } catch (e: Exception) { error = dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "记录恢复失败，请重新选择站源") }
        }
    }
    // 统一入口（优化27-C）：桌面长按快捷/深链/应用内快捷投递，落真实页面。
    val entryRequest by dev.yingzhou.app.convenience.AppEntry.pending.collectAsState()
    LaunchedEffect(entryRequest) {
        val request = entryRequest ?: return@LaunchedEffect
        dev.yingzhou.app.convenience.AppEntry.consumed()
        when (request) {
            dev.yingzhou.app.convenience.AppEntry.Request.Continue -> {
                val latest = AppGraph.library.history()
                    .firstOrNull { !it.isMetadataOnly && it.vodId.isNotBlank() }
                if (latest != null) openRecorded(latest.sourceId, latest.vodId, true)
                else {
                    push(UiRoute.Library(LibraryTab.HISTORY))
                    error = "还没有可继续播放的记录，先在首页选一部开始看，之后长按桌面图标就能一键续播"
                }
            }
            is dev.yingzhou.app.convenience.AppEntry.Request.Search -> {
                if (request.keyword.isNotBlank())
                    searchVm.updateForm(searchVm.form.value.copy(keyword = request.keyword))
                push(UiRoute.Search)
            }
            dev.yingzhou.app.convenience.AppEntry.Request.Reading -> openZone(RootTab.READING)
            dev.yingzhou.app.convenience.AppEntry.Request.Live -> openZone(RootTab.LIVE)
            dev.yingzhou.app.convenience.AppEntry.Request.History ->
                push(UiRoute.Library(LibraryTab.HISTORY))
            dev.yingzhou.app.convenience.AppEntry.Request.Favorites ->
                push(UiRoute.Library(LibraryTab.FAVORITES))
        }
    }
    BackHandler(enabled = route != null || tab != RootTab.HOME || showPush || showSites) {
        when { showPush -> showPush = false; showSites -> showSites = false; route != null -> pop()
            else -> { navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true; tab = RootTab.HOME } }
    }
    if (error.isNotBlank()) YzConfirmDialog(
        title = "操作未完成", body = error,
        confirmLabel = "关闭", cancelLabel = "",
        onConfirm = { error = "" }, onDismiss = { error = "" })
    if (showPush) PushPlaySheet(onDismiss = { showPush = false },
        onImportInterface = { url -> showPush = false; push(UiRoute.Interfaces(url)) })
    if (showSites) SitePicker(onDismiss = { showSites = false }, onSelected = { showSites = false; reload++ },
        onManage = { showSites = false; push(UiRoute.Custom) }, onContentsChanged = { reload++ })

    Box(Modifier.fillMaxSize()) {
        // 同上收窄：根只用活动主题本身，主题库列表/状态其余字段变化
        // （导入、计数等）不再触发整树重组。
        val themeLibrary = remember(context) { dev.yingzhou.app.themes.ThemeLibrary.get(context) }
        val activeLibraryTheme by remember(themeLibrary) {
            themeLibrary.state
                .map { s -> s.themes.firstOrNull { it.key == s.active } }
                .distinctUntilChanged()
        }.collectAsState(
            initial = themeLibrary.state.value.let { s ->
                s.themes.firstOrNull { it.key == s.active }
            })
        val activeTheme = if (route == null && tab == RootTab.HOME) activeLibraryTheme else null
        val allowPersonal = route != UiRoute.HomeTheme
        HomePresentation(activeTheme, allowPersonal = allowPersonal) {
        // Solid background on every page: wallpaper display is disabled.
        PageAppearanceSurface(Modifier.fillMaxSize()) {
        val clearance = if (route == null && tab.hasRootBar) bottomBarClearance() else 0.dp
        CompositionLocalProvider(LocalBottomBarClearance provides clearance) {
        Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { _ ->
            Box(Modifier.fillMaxSize()) {
                // 转场只套非视频面：短剧/直播/音乐专区含视频与自有迷你条，
                // 硬切保起播与黑闪安全（见 YzPageTransition 文件头）。
                if (route == null && tab == RootTab.HOME) YzPageEnter(navMotion, navInteracted) {
                    holder.SaveableStateProvider("home") {
                        HomeScreen(onOpenDetail = { openVod(it, null) }, onOpenSettings = { push(UiRoute.Interfaces()) },
                            onOpenSearch = { push(UiRoute.Search) }, onOpenPush = { showPush = true },
                            onOpenHistory = { push(UiRoute.Library(LibraryTab.HISTORY)) },
                            onOpenFavorites = { push(UiRoute.Library(LibraryTab.FAVORITES)) },
                            onOpenCustom = { push(UiRoute.Custom) }, reloadKey = reload, vm = homeVm)
                    }
                }
                if (route == null && tab == RootTab.DRAMA) holder.SaveableStateProvider("drama") {
                    dev.yingzhou.app.ui.drama.DramaWorkspace(onExit = {
                        navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true; tab = RootTab.HOME })
                }
                if (route == null && tab == RootTab.LIVE) holder.SaveableStateProvider("live") {
                    LiveScreen(onBack = null,
                        onManageInterfaces = { push(UiRoute.Interfaces()) },
                        onPlay = { site, vod ->
                            SearchPlaybackTarget.offer(SourceSearchResult(vod,
                                RecommendationSnapshot(site.id, "", site.extend, "LIVE", site)))
                            push(UiRoute.Player(vod.vodId))
                        })
                }
                // R7：旧阅读工作区（ReadingWorkspaceScreen）无入口——RootTab.READING
                // 只作底栏 key，底栏点按与 openZone 都拦截走 Archive，tab 从不赋
                // READING（零引用已核实），故此处不再挂载不可达分支。工作区及其
                // 子页代码标注保留不删（登录宿主 ReadingActionHost 仍在 MainActivity
                // 挂载、书源账号弹窗仍可达）；要恢复内嵌阅读时在此重新挂载并改
                // 底栏拦截，不要靠死分支冒充已接入。
                if (route == null && tab == RootTab.MUSIC) holder.SaveableStateProvider("music") {
                    dev.yingzhou.app.ui.music.MusicZoneScreen(musicRepository, musicPlayer,
                        onExit = { navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true; tab = RootTab.HOME })
                }
                if (route == null && tab == RootTab.SETTINGS) YzPageEnter(navMotion, navInteracted) {
                    // 22轮35：设置根页补状态保持，与首页/短剧/直播/音乐同口径
                    // （旧版切走再回，设置页滚动/展开态全丢）。
                    holder.SaveableStateProvider("settings") {
                    SettingsHubScreen(onInterfaces = { push(UiRoute.Interfaces()) },
                        onPlaybackSettings = { push(UiRoute.PlaybackSettings) },
                        onLogs = { push(UiRoute.Logs) },
                        onHomeTheme = { push(UiRoute.HomeTheme) },
                        onPlugins = { push(UiRoute.Plugins) },
                        onQuickImportInterfaces = { url -> push(UiRoute.Interfaces(url)) })
                    }
                }
                route?.let { current -> key(current) {
                    DestinationScope {
                        // 播放页不套转场（视频面黑闪/起播优先），其余子页
                        // 按 push/pop 方向 shared-axis 入场。
                        YzPageEnter(navMotion,
                            enabled = navInteracted && current !is UiRoute.Player) {
                        Surface(Modifier.fillMaxSize(), color = Color.Transparent) {
                            when (current) {
                                is UiRoute.Detail -> DetailScreen(
                                    vodId = current.id,
                                    onBack = pop,
                                    onPlay = { vodId, group, episode ->
                                        // 跨源条目把原源快照交给播放器，保证点集播的是详情里这条线。
                                        current.target?.let { SearchPlaybackTarget.offer(it) }
                                        push(UiRoute.Player(vodId, group, episode))
                                    },
                                    searchTarget = current.target,
                                    onSearchTitle = { title ->
                                        // push(Search) 内已 beginSession 刷新目录；
                                        // 此前先调一次再 push 又调一次，目录连抓两遍。
                                        // beginSession 不动表单，关键词先写后进页不丢。
                                        searchVm.updateForm(searchVm.form.value.copy(keyword = title))
                                        push(UiRoute.Search)
                                    },
                                )
                                is UiRoute.Folder -> FolderScreen(
                                    folder = current.vod,
                                    target = current.target,
                                    onBack = pop,
                                    onOpen = { child ->
                                        // 子条目同源：跨源文件夹的孩子继续带 origin 快照，
                                        // 文件夹套文件夹递归开层，普通片进详情。
                                        openVod(child, current.target?.copy(vod = child))
                                    },
                                )
                                is UiRoute.Player -> PlayerScreen(current.id, current.group, current.episode, pop)
                                is UiRoute.Interfaces -> SettingsScreen(onBack = pop, isRoot = true,
                                    onSelectSites = selectSites, onLocalManage = { push(UiRoute.Custom) },
                                    customSourceCount = customSourceCount, initialSubscriptionUrl = current.urlDraft)
                                UiRoute.Custom -> CustomSourcesScreen(onBack = pop, onSelected = {
                                    val selected = local.active()
                                    scope.launch {
                                        val novel = selected?.kind == LocalSourceKind.PYTHON && withContext(Dispatchers.IO) {
                                            ReadingSourceClassifier.local(selected.name, selected.path) == ReadingSourceClassifier.Group.NOVEL
                                        }
                                        if (novel && selected != null) {
                                            if (sourceBeforeManage != "py:${selected.path}") runCatching { restoreBrowsingSource(sourceBeforeManage) }
                                                .onFailure { error = "首页原站源已变更，稍后可重新选择；小说书库仍可打开。" }
                                            readingVm.refreshSources(preferredSourceId = "py:${selected.path}")
                                            openArchiveReading()
                                        } else {
                                            AppGraph.content.subscriptions.selectConfig("local")
                                            selected?.let { local.activate(it.id) }; reload++
                                            tab = RootTab.HOME
                                        }
                                        navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true
                                        route = null; stack = emptyList()
                                    }
                                })
                                UiRoute.Search -> SearchScreen(onBack = pop, vm = searchVm,
                                    onOpenSourceResult = { result -> openVod(result.vod, result) },
                                    onStartResults = { push(UiRoute.SearchResults) },
                                    onOpenDiscover = { push(UiRoute.Discover) },
                                    onOpenInterfaces = { push(UiRoute.Interfaces()) })
                                UiRoute.SearchResults -> SearchResultsScreen(vm = searchVm, onBack = pop,
                                    onOpenSourceResult = { result -> openVod(result.vod, result) })
                                UiRoute.Discover -> dev.yingzhou.app.ui.recommend.RecommendScreen(
                                    onPlay = { result -> openVod(result.vod, result) },
                                    onBack = pop)
                                UiRoute.Logs -> LogScreen(pop)
                                UiRoute.HomeTheme -> AppearanceCenter(pop, homeVm, onTelegram = { push(UiRoute.Telegram) }, onCloudPan = { push(UiRoute.CloudPan) })
                                UiRoute.PlaybackSettings -> PlaybackPreferencesScreen(pop)
                                UiRoute.CloudPan -> dev.yingzhou.app.ui.settings.CloudPanScreen(pop)
                                UiRoute.Telegram -> TelegramScreen(pop)
                                UiRoute.Plugins -> PluginManagerScreen(pop)
                                is UiRoute.Library -> LibraryScreen(current.tab,
                                    { source, id -> openRecorded(source, id, false) },
                                    { source, id -> openRecorded(source, id, true) },
                                    onOpenSearch = { push(UiRoute.Search) })
                            }
                        }
                        }
                    }
                } }
            }
        }
        // 听歌/听书退出专区后的悬浮小圆框宿主在底栏之后绘制（见下方），
        // 专区内仍用各自的迷你条/听书面板，不重复出现。
        if (route == null && tab.hasRootBar) {
            val visibleKeys = NavTabs.visible(hiddenNav)
            GlassBottomBar(visibleKeys.indexOf(tab.key).coerceAtLeast(0), { index ->
                val next = RootTab.entries.first { it.key == visibleKeys[index] }
                if (next == RootTab.READING) {
                    // 阅读入口切到 Archive 本体，不切旧阅读页签。
                    openArchiveReading()
                } else {
                    if (tab == RootTab.SETTINGS && next == RootTab.HOME) reload++
                    if (next != tab) {
                        perfTabToken = dev.yingzhou.app.diagnostics.PerfTrace.begin("tab-switch")
                        navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true
                    }
                    tab = next
                }
            }, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding(),
                navigationStyle, rootFive = true, hiddenRoot = hiddenNav)
        }
        // 优化17：悬浮圆框隔离为子组合（见 FloatingOrbs）。音乐进度每
        // 250ms 发射全量状态，此前在导航根 collect，当前页（首页网格/
        // 详情/播放页）被拖着每秒重组 4 次，滑动一卡一卡。
        FloatingOrbs(
            musicPlayer = musicPlayer,
            inMusicZone = route == null && tab == RootTab.MUSIC,
            onPlayerRoute = route is UiRoute.Player,
            onReturnMusic = { openZone(RootTab.MUSIC) },
            onReturnSpeech = {
                val speech = dev.yingzhou.app.ui.reader.ReaderSpeechSession
                val vodId = speech.vodId
                if (vodId.isBlank()) {
                    route = null; stack = emptyList(); openArchiveReading()
                } else scope.launch {
                    try {
                        restoreBrowsingSource(speech.sourceId); reload++
                        stack = emptyList()
                        route = UiRoute.Player(vodId, speech.groupIndex,
                            speech.episodeIndex)
                    } catch (e: Exception) {
                        error = dev.yingzhou.app.diagnostics.HumanError.sanitize(e.message, "回阅读专区失败，请从书架重新打开")
                    }
                }
            },
        )
        }
        }
        }
    }
}

/**
 * 悬浮小圆框宿主（听歌/听书）：独立组合只为隔离高频状态——音乐进度
 * 250ms 一发射、听书位置随朗读推进，读它们的只有圆框自己，
 * 不再拖导航根与当前页一起重组（优化17）。
 */
@Composable
private fun FloatingOrbs(
    musicPlayer: dev.yingzhou.app.music.MusicPlayer,
    inMusicZone: Boolean,
    onPlayerRoute: Boolean,
    onReturnMusic: () -> Unit,
    onReturnSpeech: () -> Unit,
) {
    val musicState by musicPlayer.state.collectAsState()
    // ---- 悬浮小圆框：听歌（退出音乐专区）+ 听书（退出阅读页）----
    // 显隐口径见 AudioOrbRules.visible；视频播放页隐藏、退出自动回来。
    val speech = dev.yingzhou.app.ui.reader.ReaderSpeechSession
    val speechController = speech.controller
    val speechPlaying = speechController?.playing == true
    val speechPosition = speechController?.position ?: 0
    val speechLength = speechController?.textLength ?: 0
    // 听书在专区外读完：释放会话，小圆框随之消失。
    LaunchedEffect(speech.detached, speechPlaying, speechPosition, speechLength) {
        if (speech.detached && speechController?.finished == true) speech.release()
    }
    val musicOrbVisible = dev.yingzhou.app.ui.floating.AudioOrbRules.visible(
        hasContent = musicState.current != null,
        inOwnZone = inMusicZone,
        onPlayerRoute = onPlayerRoute,
    )
    val speechOrbVisible = dev.yingzhou.app.ui.floating.AudioOrbRules.visible(
        hasContent = speech.detached && speechController?.hasContent == true,
        inOwnZone = false,
        onPlayerRoute = onPlayerRoute,
    )
    if (musicOrbVisible) {
        val song = musicState.current!!
        dev.yingzhou.app.ui.floating.FloatingAudioOrb(
            content = dev.yingzhou.app.ui.floating.AudioOrbContent(
                kind = dev.yingzhou.app.ui.floating.AudioOrbKind.MUSIC,
                title = song.title,
                subtitle = song.artist.ifBlank { song.album },
                cover = song.cover.ifBlank { musicState.coverUrl },
                // 以播放意图为准：取链/缓冲期 isPlaying=false，
                // 显示已暂停会让暂停看起来无效。
                playing = dev.yingzhou.app.ui.floating.AudioOrbRules
                    .effectivePlaying(musicState.isPlaying, musicState.wantPlay),
                loading = musicState.isLoading && musicState.wantPlay,
                progress = dev.yingzhou.app.ui.floating.AudioOrbRules.progress(
                    musicState.positionMs, musicState.durationMs),
                progressLabel = if (musicState.durationMs > 0)
                    "${dev.yingzhou.app.ui.floating.AudioOrbRules.timeLabel(musicState.positionMs)} / " +
                        dev.yingzhou.app.ui.floating.AudioOrbRules.timeLabel(musicState.durationMs)
                    else "",
                error = musicState.error,
            ),
            stackIndex = 0,
            onToggle = { musicPlayer.togglePlay() },
            onClose = { musicPlayer.stop() },
            onReturnZone = onReturnMusic,
            onNext = { musicPlayer.next() },
            onPrevious = { musicPlayer.previous() },
        )
    }
    if (speechOrbVisible) {
        dev.yingzhou.app.ui.floating.FloatingAudioOrb(
            content = dev.yingzhou.app.ui.floating.AudioOrbContent(
                kind = dev.yingzhou.app.ui.floating.AudioOrbKind.SPEECH,
                title = speech.bookTitle.ifBlank { "听书" },
                subtitle = speech.chapterTitle,
                playing = speechPlaying,
                progress = dev.yingzhou.app.ui.floating.AudioOrbRules.speechProgress(
                    speechPosition, speechLength),
                progressLabel = if (speechLength > 0)
                    "本章 $speechPosition / $speechLength 字" else "",
            ),
            stackIndex = if (musicOrbVisible) 1 else 0,
            onToggle = { speech.toggle() },
            onClose = { speech.release() },
            onReturnZone = onReturnSpeech,
        )
    }
}

@Composable
private fun DestinationScope(content: @Composable () -> Unit) {
    val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

private suspend fun restoreBrowsingSource(source: String) {
    val repo = AppGraph.content
    repo.awaitReady()
    when {
        source.startsWith("sub:") -> repo.subscriptions.select(source)
        source.startsWith("custom:") -> { repo.subscriptions.selectConfig("local"); repo.local.activate(source) }
        source.startsWith("py:") -> {
            repo.subscriptions.selectConfig("local")
            val path = source.removePrefix("py:")
            val record = repo.local.recordByPath(path)
            if (record != null) repo.local.activate(record.id) else {
                AppGraph.settings.activeCustomSourceId = ""; AppGraph.settings.activeSourcePath = path
            }
        }
        source.startsWith("cms:") -> {
            repo.subscriptions.selectConfig("local")
            val url = source.removePrefix("cms:")
            val entry = repo.local.state.value.entries.firstOrNull { it.kind == LocalSourceKind.HTTP && it.url == url }
            if (entry != null) repo.local.activate(entry.id) else {
                AppGraph.settings.activeCustomSourceId = ""; AppGraph.settings.activeSourcePath = ""; AppGraph.settings.cmsApiUrl = url
            }
        }
    }
}
