package dev.yingzhou.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import dev.yingzhou.app.ui.player.MiniPlayerHost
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
    // 优化35：直播与阅读/听歌/短剧一样是独立区块——主底栏只作入口，
    // 点击进入区块自有页头/底栏界面，进入后不叠根底栏、不与主界面
    // 混排；退出（底栏返回主页/页头返回/系统返回退到区块首页后再退）
    // 回 HOME。根底栏只剩首页/设置两个主界面页。
    val hasRootBar get() = this == HOME || this == SETTINGS
}
private sealed interface UiRoute {
    /** 影片详情预览（介绍+选集）：次入口（播放页钮/收藏历史/深链），点卡不再先经这里。 */
    data class Detail(val id: String, val target: SourceSearchResult? = null) : UiRoute
    /** 文件夹型条目（vod_tag=folder）：带条目快照开列表页，跨源时带 origin。 */
    data class Folder(val vod: Vod, val target: SourceSearchResult? = null) : UiRoute
    /** 播放页：进页即起播。target 为跨源快照，供「详情预览」入口带原源进详情。 */
    data class Player(val id: String, val group: Int = -1, val episode: Int = -1,
        val target: SourceSearchResult? = null) : UiRoute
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
    /** 路5 插件页：底栏/首页卡/设置项入口落点，页面描述宿主渲染。 */
    data class PluginPage(val pluginId: String, val slot: String, val title: String) : UiRoute
    data class Library(val tab: LibraryTab) : UiRoute
}

/** Routes own their view-model lifetime; a popped player never finishes resolving in the background. */
@Composable
fun RefinedNavHost() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 进程被杀导航恢复：快照走 rememberSaveable(Bundle)，系统回收后
    // 回到原页签+原路由栈，不再落首页丢上下文（NavStateStore 编解码）。
    var navSaved by rememberSaveable { mutableStateOf("") }
    val restored = remember { NavStateStore.decode(navSaved) }
    var tab by remember {
        mutableStateOf(RootTab.entries.firstOrNull { it.key == restored?.tabKey }
            ?.takeIf { it != RootTab.READING } ?: RootTab.HOME)
    }
    var route by remember {
        mutableStateOf(restored?.routeTokens?.lastOrNull()?.let(::routeFromToken))
    }
    var stack by remember {
        mutableStateOf(restored?.routeTokens?.dropLast(1)
            ?.mapNotNull(::routeFromToken).orEmpty()
            .filterIndexed { i, r -> i == 0 || r != restored?.routeTokens
                ?.dropLast(1)?.mapNotNull(::routeFromToken)?.getOrNull(i - 1) })
    }
    LaunchedEffect(tab, route, stack) {
        navSaved = NavStateStore.encode(NavSnapshot(
            tab.key, (stack + listOfNotNull(route)).map(::routeToToken)))
    }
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
    // 重置根底栏（路A）：RootBarDynamic 推导——只主页/[已启用插件
    // 区块]/设置，阅读/音乐/直播/导入源/插件中心装插件才出现，
    // 未装不占底栏、停用消失，无插件时只剩主页+设置两键。注册表
    // 异步加载未回时先用空插件注册表兜底（compose 只认插件区块，
    // 兜底恒两键），插件回来再补位，不闪假区块。
    val zoneModules = dev.yingzhou.app.ui.plugin.rememberZoneModules(hiddenNav)
    val rootBar = dev.yingzhou.app.plugin.RootBarDynamic.compose(
        zoneModules.ifEmpty {
            dev.yingzhou.app.plugin.ZoneModules.registry(
                dev.yingzhou.app.BuildConfig.VERSION_NAME, hiddenNav, emptyList())
        })
    // 已装且启用的五区块 key（底栏/入口显隐同源，PluginRepositoryRules）。
    val visibleZoneKeys = dev.yingzhou.app.plugin.PluginRepositoryRules
        .INSTALLABLE_ZONES.filter { zone ->
            zoneModules.any { state ->
                state.enabled &&
                    state.decl.kind ==
                        dev.yingzhou.app.plugin.ZoneModuleKind.PLUGIN &&
                    state.decl.zoneId in zone.zoneIds
            }
        }.map { it.key }.toSet()
    LaunchedEffect(rootBar, visibleZoneKeys, route) {
        // 正在看的原生区块对应插件被停用/卸载（或进程恢复落到未装
        // 区块）：回主页，不留无入口孤岛。主页/设置恒在不踢。
        if (zoneModules.isNotEmpty() && route == null &&
            tab != RootTab.HOME && tab != RootTab.SETTINGS &&
            tab.key !in visibleZoneKeys) tab = RootTab.HOME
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
    // 卡片点击统一分发（全部入口共用）：哥哥拍板点视频直接进入播放起播，
    // 取代优化54先预览；folder 仍进文件夹列表。详情预览保留次入口
    // （播放页「详情预览」钮、收藏/历史点开、深链）。判定走
    // SkeletonWiring.decideTap，文件夹只认协议 vod_tag（FolderRules）。
    val openVod: (Vod, SourceSearchResult?) -> Unit = { vod, target ->
        val decision = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.decideTap(
            dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.TapIntent.CARD,
            isFolder = FolderRules.openTarget(vod) == FolderRules.OpenTarget.FOLDER)
        when (decision.destination) {
            dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.TapDestination.FOLDER ->
                push(UiRoute.Folder(vod, target))
            dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.TapDestination.DETAIL ->
                push(UiRoute.Detail(vod.vodId, target))
            dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.TapDestination.PLAYER -> {
                // 跨源条目先交接原源快照，播放器认原站源不起播错站；
                // group/episode=-1 由播放器按续播/首个可播集决策。
                target?.let { SearchPlaybackTarget.offer(it) }
                push(UiRoute.Player(vod.vodId, target = target))
            }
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
        if (zoneModules.isNotEmpty() && zone.key !in visibleZoneKeys) {
            // 未装对应插件：入口隐藏口径下快捷/深链也不直达区块，
            // 落设置插件仓库去安装，不摆空壳。
            navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true
            route = null; stack = emptyList(); tab = RootTab.SETTINGS
            error = "「${dev.yingzhou.app.plugin.PluginRepositoryRules
                .INSTALLABLE_ZONES.firstOrNull { it.key == zone.key }
                ?.title ?: zone.key}」区块还没装插件，先在设置「插件仓库」安装并启用，装好后底栏会出现入口"
        } else {
        AppearanceStore.get(context).update { it.copy(hiddenNav = it.hiddenNav - zone.key) }
        dev.yingzhou.app.convenience.ZoneVisibilityStore(context).setVisible(zone.key, true)
        if (zone == RootTab.READING) {
            openArchiveReading()
        } else {
            navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true
            route = null; stack = emptyList(); tab = zone
        }
        }
    }
    val selectSites: (String) -> Unit = { id -> AppGraph.content.subscriptions.selectConfig(id); showSites = true }
    val openPlayback by PlaybackNavigation.open.collectAsState()
    LaunchedEffect(openPlayback) {
        openPlayback?.let { item -> push(UiRoute.Player(item.vodId, item.groupIndex, item.episodeIndex)); PlaybackNavigation.consumed() }
    }
    LaunchedEffect(Unit) { AppGraph.content.awaitReady() }
    val openRecorded: (String, String, Boolean, Int, Int) -> Unit =
        { sourceId, vodId, resume, group, episode ->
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
                        // 收藏/历史点开是详情预览保留入口；「继续播放」直达播放器续播。
                        // py 书架带章节坐标时直达该章目录位（小说/漫画不走视频取链）。
                        push(when {
                            resume && group >= 0 && episode >= 0 ->
                                UiRoute.Player(vodId, group, episode)
                            resume -> UiRoute.Player(vodId)
                            else -> UiRoute.Detail(vodId)
                        })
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
                if (latest != null) openRecorded(latest.sourceId, latest.vodId, true, -1, -1)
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
            dev.yingzhou.app.convenience.AppEntry.Request.Follow ->
                push(UiRoute.Library(LibraryTab.FOLLOW))
            is dev.yingzhou.app.convenience.AppEntry.Request.Detail ->
                openRecorded(request.sourceId, request.vodId, request.resume, request.group, request.episode)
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
                            onOpenCustom = { push(UiRoute.Custom) }, reloadKey = reload, vm = homeVm,
                            onOpenPlugin = { entry ->
                                push(UiRoute.PluginPage(entry.pluginId, entry.slot, entry.title)) },
                            // 插件中心装插件才有入口：未装船舱菜单不摆，
                            // 安装走设置「插件仓库」功能区。
                            onOpenPluginCenter =
                                if ("plugin-center" in visibleZoneKeys)
                                    ({ push(UiRoute.Plugins) }) else null)
                    }
                }
                if (route == null && tab == RootTab.DRAMA) holder.SaveableStateProvider("drama") {
                    dev.yingzhou.app.ui.drama.DramaWorkspace(onExit = {
                        navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true; tab = RootTab.HOME })
                }
                // 直播独立区块（优化35）：入口（主底栏/桌面快捷/openZone）
                // 点击进区块，区块内播放/接口管理压栈返回仍落回区块，
                // onExit 才回主界面；与音乐专区 onExit 同口径。
                if (route == null && tab == RootTab.LIVE) holder.SaveableStateProvider("live") {
                    LiveScreen(onExit = {
                            navMotion = YzNavMotion.FADE_THROUGH
                            navInteracted = true; tab = RootTab.HOME
                        },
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
                        onOpenPlugin = { entry ->
                            push(UiRoute.PluginPage(entry.pluginId, entry.slot, entry.title)) },
                        onQuickImportInterfaces = { url -> push(UiRoute.Interfaces(url)) })
                    }
                }
                route?.let { current -> key(current) {
                    // 路由栈保活：栈内页状态（滚动/筛选）按 routeKey 保活，
                    // pop 回去不丢位置；VM store 保留最近 4 个非播放目的地。
                    holder.SaveableStateProvider(routeToToken(current)) {
                    DestinationScope(current) {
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
                                        push(UiRoute.Player(vodId, group, episode, current.target))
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
                                        // 文件夹套文件夹递归开层，普通片直达播放起播。
                                        openVod(child, current.target?.copy(vod = child))
                                    },
                                )
                                is UiRoute.Player -> PlayerScreen(current.id, current.group, current.episode, pop,
                                    // 详情预览保留入口：带跨源快照进详情，返回回本播放页续播。
                                    onOpenDetail = { push(UiRoute.Detail(current.id, current.target)) })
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
                                // 优化38 插件中心独立区块：底栏返回主页清栈回 HOME，
                                // 页头返回仍 pop 回来源（船舱/设置）。
                                UiRoute.Plugins -> PluginManagerScreen(pop, onExitHome = {
                                    navMotion = YzNavMotion.FADE_THROUGH
                                    navInteracted = true
                                    route = null; stack = emptyList()
                                    tab = RootTab.HOME
                                })
                                is UiRoute.PluginPage ->
                                    dev.yingzhou.app.ui.plugin.PluginPageScreen(
                                        current.pluginId, current.slot, current.title, pop,
                                        onExitHome = {
                                            navMotion = YzNavMotion.FADE_THROUGH
                                            navInteracted = true
                                            route = null; stack = emptyList()
                                            tab = RootTab.HOME
                                        })
                                is UiRoute.Library -> LibraryScreen(current.tab,
                                    { source, id -> openRecorded(source, id, false, -1, -1) },
                                    { source, id -> openRecorded(source, id, true, -1, -1) },
                                    onOpenSearch = { push(UiRoute.Search) },
                                    onSearchTitle = { title ->
                                        searchVm.updateForm(
                                            searchVm.form.value.copy(keyword = title))
                                        push(UiRoute.Search)
                                    },
                                    onSwitchTab = { push(UiRoute.Library(it)) },
                                    onContinuePyShelf = { entry ->
                                        openRecorded(entry.sourceId, entry.vodId, true,
                                            entry.groupIndex, entry.episodeIndex)
                                    })
                            }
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
            // 动态根栏点按分发：主页/设置切根页签；插件区块是动作键
            // 进独立界面（插件中心区块进仓库页，其余调插件 open 页），
            // 根页签不变。未装/停用区块不在清单里，点不到也看不到。
            GlassBottomBar(
                rootBar.items.indexOfFirst { it.id == tab.key }.coerceAtLeast(0),
                { index ->
                    val item = rootBar.items.getOrNull(index)
                    when (item?.kind) {
                        dev.yingzhou.app.plugin.RootBarDynamic.Kind.HOST_PLUGIN_CENTER ->
                            push(UiRoute.Plugins)
                        dev.yingzhou.app.plugin.RootBarDynamic.Kind.PLUGIN_ZONE ->
                            item?.let {
                                push(UiRoute.PluginPage(
                                    it.ownerId, "bottom_bar", it.pageTitle))
                            }
                        else -> {
                            val next = RootTab.entries
                                .firstOrNull { it.key == item?.id } ?: RootTab.HOME
                            if (next == RootTab.READING) {
                                // 阅读入口切到 Archive 本体，不切旧阅读页签。
                                openArchiveReading()
                            } else {
                                if (tab == RootTab.SETTINGS && next == RootTab.HOME) reload++
                                if (next != tab) {
                                    perfTabToken = dev.yingzhou.app.diagnostics.PerfTrace
                                        .begin("tab-switch")
                                    navMotion = YzNavMotion.FADE_THROUGH; navInteracted = true
                                }
                                tab = next
                            }
                        }
                    }
                },
                Modifier.align(androidx.compose.ui.Alignment.BottomCenter)
                    .navigationBarsPadding(),
                navigationStyle, rootFive = true, hiddenRoot = hiddenNav,
                dynamicRootItems = rootBar.items.map {
                    Triple(it.id, it.title, it.icon) },
                dynamicActionIds = rootBar.items
                    .filter { it.isAction }.map { it.id }.toSet())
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
        // 优化58 路1 应用内悬浮小窗宿主：播放页返回落小窗续播，
        // 浏览/选集/搜索时悬浮（可拖拽吸附/关闭真停/点开放大）。
        // 在播放页或系统 PiP 中隐藏，渲染面只归一处；放大走
        // PlaybackNavigation.target 恢复服务条目，不重新取址。
        val inPip by PictureInPictureSupport.inPip.collectAsState()
        MiniPlayerHost(
            visible = route !is UiRoute.Player && !inPip,
            bottomInsetDp = if (route == null && tab.hasRootBar) 96f else 28f,
            onExpand = { item ->
                PlaybackNavigation.target(item)
                push(UiRoute.Player(item.vodId, item.groupIndex, item.episodeIndex))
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

// 目的地 VM store 保留表（进程内）：pop 后短时保留，push 回同页 VM 不重建
// （列表数据/滚动锚点在 VM 的不重拉）；上限与淘汰见 NavKeepAlivePolicy。
// 播放页不保留：pop 即释放，防播放器后台续跑（文件头口径不变）。
private val retainedStores = mutableMapOf<String, ViewModelStore>()

@Composable
private fun DestinationScope(route: UiRoute, content: @Composable () -> Unit) {
    val key = routeToToken(route)
    val retain = route !is UiRoute.Player
    val owner = remember(key) {
        val store = if (retain) retainedStores.getOrPut(key) { ViewModelStore() }
            else ViewModelStore()
        object : ViewModelStoreOwner { override val viewModelStore = store }
    }
    DisposableEffect(owner) {
        onDispose {
            if (!retain) {
                owner.viewModelStore.clear()
            } else {
                // 超出保留上限淘汰最旧（插入序），被淘汰者真正释放 VM。
                val evict = NavKeepAlivePolicy.evictKeys(
                    retainedStores.keys.toList(), retainedStores.keys)
                evict.forEach { retainedStores.remove(it)?.clear() }
            }
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner, content = content)
}

/** UiRoute → 持久 token。跨源快照 target 不入 Bundle（体积/失效风险），
 *  进程恢复后详情按 id 从当前源重拉；文件夹存最小展示字段。 */
private fun routeToToken(route: UiRoute): String {
    fun e(v: String) = NavStateStore.escapeField(v)
    return when (route) {
        is UiRoute.Detail -> "detail:" + e(route.id)
        is UiRoute.Folder -> "folder:" + listOf(route.vod.vodId, route.vod.vodName,
            route.vod.vodPic, route.vod.vodRemarks, route.vod.typeName, route.vod.vodTag)
            .joinToString("|") { e(it) }
        is UiRoute.Player -> "player:${e(route.id)}:${route.group}:${route.episode}"
        is UiRoute.Interfaces -> "interfaces:" + e(route.urlDraft.orEmpty())
        UiRoute.Custom -> "custom"
        UiRoute.Search -> "search"
        UiRoute.SearchResults -> "searchresults"
        UiRoute.Discover -> "discover"
        UiRoute.Logs -> "logs"
        UiRoute.HomeTheme -> "hometheme"
        UiRoute.PlaybackSettings -> "playback"
        UiRoute.CloudPan -> "cloudpan"
        UiRoute.Telegram -> "telegram"
        UiRoute.Plugins -> "plugins"
        is UiRoute.PluginPage -> "pluginpage:" + listOf(route.pluginId, route.slot, route.title)
            .joinToString("|") { e(it) }
        is UiRoute.Library -> "library:" + route.tab.name
    }
}

private fun routeFromToken(token: String): UiRoute? {
    fun u(v: String) = NavStateStore.unescapeField(v)
    val type = token.substringBefore(':')
    val rest = token.substringAfter(':', "")
    return when (type) {
        "detail" -> u(rest).takeIf { it.isNotBlank() }?.let { UiRoute.Detail(it) }
        "folder" -> {
            val parts = rest.split("|").map(::u)
            if (parts.size < 6 || parts[0].isBlank()) null else UiRoute.Folder(
                Vod(vodId = parts[0], vodName = parts[1], vodPic = parts[2],
                    vodRemarks = parts[3], typeName = parts[4], vodTag = parts[5]))
        }
        "player" -> {
            val parts = rest.split(":")
            if (parts.isEmpty() || u(parts[0]).isBlank()) null else UiRoute.Player(
                u(parts[0]), parts.getOrNull(1)?.toIntOrNull() ?: -1,
                parts.getOrNull(2)?.toIntOrNull() ?: -1)
        }
        "interfaces" -> UiRoute.Interfaces(u(rest).ifBlank { null })
        "custom" -> UiRoute.Custom
        "search" -> UiRoute.Search
        // 搜索结果页依赖内存中的搜索会话，进程恢复落回搜索页重搜，
        // 不恢复成空结果页冒充无结果（统一错误模型五态口径）。
        "searchresults" -> UiRoute.Search
        "discover" -> UiRoute.Discover
        "logs" -> UiRoute.Logs
        "hometheme" -> UiRoute.HomeTheme
        "playback" -> UiRoute.PlaybackSettings
        "cloudpan" -> UiRoute.CloudPan
        "telegram" -> UiRoute.Telegram
        "plugins" -> UiRoute.Plugins
        "pluginpage" -> rest.split("|").map(::u).takeIf { it.size >= 3 && it[0].isNotBlank() }
            ?.let { UiRoute.PluginPage(it[0], it[1], it[2]) }
        "library" -> runCatching { LibraryTab.valueOf(rest) }.getOrNull()
            ?.let { UiRoute.Library(it) }
        else -> null
    }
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
