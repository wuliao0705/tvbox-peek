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
import dev.yingzhou.app.ui.library.*
import dev.yingzhou.app.ui.settings.*
import dev.yingzhou.app.ui.push.PushPlaySheet
import dev.yingzhou.app.ui.appearance.*
import dev.yingzhou.app.ui.reader.ReadingWorkspaceScreen
import dev.yingzhou.app.ui.live.LiveScreen
import dev.yingzhou.app.ui.telegram.TelegramScreen
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SourceSearchResult
import dev.yingzhou.app.ui.reader.ReadingHubViewModel
import dev.yingzhou.app.ui.player.SearchPlaybackTarget
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import dev.yingzhou.app.reader.ReadingSourceClassifier

private enum class RootTab(val key: String) {
    HOME("home"), RECOMMEND("recommend"), DRAMA("drama"), LIVE("live"), READING("reading"),
    MUSIC("music"), HTML("html"), SETTINGS("settings");
    // 直播/HTML 是专门区块且根页保留底栏；短剧/阅读/音乐有自己的底栏/迷你条，
    // 进入后不叠根底栏（音乐口径不变）。
    val hasRootBar get() = this == HOME || this == RECOMMEND || this == LIVE ||
        this == HTML || this == SETTINGS
}
private sealed interface UiRoute {
    /** 影片详情（豆瓣式介绍+选集）：点影片先进这里，点选集才进 Player。 */
    data class Detail(val id: String, val target: SourceSearchResult? = null) : UiRoute
    data class Player(val id: String, val group: Int = -1, val episode: Int = -1) : UiRoute
    data class Interfaces(val urlDraft: String? = null) : UiRoute
    data object Custom : UiRoute
    data object Live : UiRoute
    data object Search : UiRoute
    data object SearchResults : UiRoute
    data object Logs : UiRoute
    data object Appearance : UiRoute
    data object HomeTheme : UiRoute
    data object PlaybackSettings : UiRoute
    data object CloudPan : UiRoute
    data object Telegram : UiRoute
    data object Plugins : UiRoute
    data object Blocks : UiRoute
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
    var showPush by remember { mutableStateOf(false) }
    var showSites by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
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
    val musicState by musicPlayer.state.collectAsState()
    val local = AppGraph.content.local
    val localState by local.state.collectAsState()
    val navigationStyle = LocalThemeNavigation.current
    val appearance by remember(context) { AppearanceStore.get(context) }.state.collectAsState()
    val hiddenNav = appearance.hiddenNav
    // 正在看的根页被隐藏时回到首页，避免无入口的孤岛页面。
    LaunchedEffect(hiddenNav) {
        // 发现榜单墙可从搜索进入（C+D），底栏隐藏时也不弹回首页。
        if (route == null && tab != RootTab.RECOMMEND && tab.key !in NavTabs.visible(hiddenNav)) tab = RootTab.HOME
    }
    val push: (UiRoute) -> Unit = { next ->
        if (next == UiRoute.Search && route != UiRoute.Search && route != UiRoute.SearchResults) searchVm.beginSession()
        if (next is UiRoute.Interfaces || next is UiRoute.Custom) {
            beforeManage = AppGraph.settings.sourceFingerprint()
            sourceBeforeManage = AppGraph.library.currentSourceId()
        }
        if (route != next) { route?.let { stack = stack + it }; route = next }
    }
    val pop: () -> Unit = {
        if (route == UiRoute.SearchResults) searchVm.leaveResults()
        if (route == UiRoute.Search) searchVm.cancelSearch()
        if (AppGraph.settings.sourceFingerprint() != beforeManage && (route is UiRoute.Interfaces || route is UiRoute.Custom)) reload++
        route = stack.lastOrNull(); stack = stack.dropLast(if (stack.isEmpty()) 0 else 1)
    }
    // 从设置/首页打开被隐藏的区块：先恢复显示（双写旧存储）再切过去，不留孤岛。
    // 阅读区块 = 阅读 Archive 整套嵌入（:archive，GPL-3.0）：点阅读直接启动
    // Archive 自己的 MainActivity（书架/发现/订阅/我的全套原页面，singleTask），
    // 返回键退出回映舟；旧映舟阅读页代码暂保留不删，但不再从底栏/专区入口进入。
    val openArchiveReading: () -> Unit = {
        // 日夜单源：进阅读前把映舟日夜投影到 Archive prefs，避免两套模式脱节
        runCatching {
            val mode = AppearanceStore.get(context).state.value.themeMode
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val archiveMode = when (mode) {
                "light" -> "1"; "dark" -> "2"
                "schedule" -> if (hour >= 19 || hour < 7) "2" else "1"
                else -> "0"
            }
            context.getSharedPreferences(context.packageName + "_preferences", android.content.Context.MODE_PRIVATE)
                .edit().putString("themeMode", archiveMode).apply()
        }
        // 首启空源兜底：进阅读前确保默认书源已导入 Archive（已导入时仅读标记，
        // 立即返回；未导入在 IO 线程导入完再打开，避免发现页空源）。
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    dev.yingzhou.app.reader.ArchiveDefaultSources.ensureImported(context)
                }
            }
            context.startActivity(
                android.content.Intent(context, io.legado.app.ui.main.MainActivity::class.java)
            )
        }
    }
    val openZone: (RootTab) -> Unit = { zone ->
        AppearanceStore.get(context).update { it.copy(hiddenNav = it.hiddenNav - zone.key) }
        dev.yingzhou.app.convenience.ZoneVisibilityStore(context).setVisible(zone.key, true)
        if (zone == RootTab.READING) {
            openArchiveReading()
        } else {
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
                    // 收藏/历史点开先进详情选集；「继续播放」才直达播放器续播。
                    push(if (resume) UiRoute.Player(vodId) else UiRoute.Detail(vodId))
                }
            } catch (e: Exception) { error = e.message ?: "记录恢复失败，请重新选择站源" }
        }
    }
    BackHandler(enabled = route != null || tab != RootTab.HOME || showPush || showSites) {
        when { showPush -> showPush = false; showSites -> showSites = false; route != null -> pop(); else -> tab = RootTab.HOME }
    }
    if (error.isNotBlank()) AlertDialog(onDismissRequest = { error = "" }, title = { Text("操作未完成") },
        text = { Text(error) }, confirmButton = { TextButton(onClick = { error = "" }) { Text("关闭") } })
    if (showPush) PushPlaySheet(onDismiss = { showPush = false }, onOpenPlayer = {},
        onImportInterface = { url -> showPush = false; push(UiRoute.Interfaces(url)) })
    if (showSites) SitePicker(onDismiss = { showSites = false }, onSelected = { showSites = false; reload++ },
        onManage = { showSites = false; push(UiRoute.Custom) }, onContentsChanged = { reload++ })

    Box(Modifier.fillMaxSize()) {
        val library by remember(context) { dev.yingzhou.app.themes.ThemeLibrary.get(context) }.state.collectAsState()
        val activeTheme = if (route == null && tab == RootTab.HOME) library.themes.firstOrNull { it.key == library.active } else null
        val allowPersonal = route != UiRoute.Appearance && route != UiRoute.HomeTheme
        HomePresentation(activeTheme, allowPersonal = allowPersonal) {
        // Solid background on every page: wallpaper display is disabled.
        PageAppearanceSurface(Modifier.fillMaxSize()) {
        val clearance = if (route == null && tab.hasRootBar) bottomBarClearance() else 0.dp
        CompositionLocalProvider(LocalBottomBarClearance provides clearance) {
        Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { _ ->
            Box(Modifier.fillMaxSize()) {
                if (route == null && tab == RootTab.HOME) holder.SaveableStateProvider("home") {
                    HomeScreen(onOpenDetail = { push(UiRoute.Detail(it.vodId)) }, onOpenSettings = { push(UiRoute.Interfaces()) },
                        onOpenSearch = { push(UiRoute.Search) }, onOpenPush = { showPush = true },
                        onOpenHistory = { push(UiRoute.Library(LibraryTab.HISTORY)) },
                        onOpenFavorites = { push(UiRoute.Library(LibraryTab.FAVORITES)) },
                        onOpenCustom = { push(UiRoute.Custom) }, onOpenLive = { openZone(RootTab.LIVE) }, reloadKey = reload, vm = homeVm)
                }
                if (route == null && tab == RootTab.RECOMMEND) holder.SaveableStateProvider("recommend") {
                    dev.yingzhou.app.ui.recommend.RecommendScreen(onPlay = { result ->
                        push(UiRoute.Detail(result.vod.vodId, result))
                    })
                }
                if (route == null && tab == RootTab.DRAMA) holder.SaveableStateProvider("drama") {
                    dev.yingzhou.app.ui.drama.DramaWorkspace(onExit = { tab = RootTab.HOME })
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
                if (route == null && tab == RootTab.READING) holder.SaveableStateProvider("reading") {
                    ReadingWorkspaceScreen(readingVm, onExit = { tab = RootTab.HOME }, onOpen = { result, group, chapter ->
                        SearchPlaybackTarget.offer(result); push(UiRoute.Player(result.vod.vodId, group, chapter))
                    }, onInterfaces = { push(UiRoute.Interfaces()) }, revision = localState.entries)
                }
                if (route == null && tab == RootTab.MUSIC) holder.SaveableStateProvider("music") {
                    dev.yingzhou.app.ui.music.MusicZoneScreen(musicRepository, musicPlayer,
                        onExit = { tab = RootTab.HOME })
                }
                if (route == null && tab == RootTab.HTML) holder.SaveableStateProvider("html") {
                    dev.yingzhou.app.ui.htmlzone.HtmlZoneScreen(onSearch = { title ->
                        searchVm.beginSession()
                        searchVm.updateForm(searchVm.form.value.copy(keyword = title))
                        push(UiRoute.Search)
                    })
                }
                if (route == null && tab == RootTab.SETTINGS) {
                    SettingsHubScreen(onInterfaces = { push(UiRoute.Interfaces()) },
                        onPlaybackSettings = { push(UiRoute.PlaybackSettings) },
                        onLogs = { push(UiRoute.Logs) },
                        onHomeTheme = { push(UiRoute.HomeTheme) }, onLive = { openZone(RootTab.LIVE) },
                        onCloudPan = { push(UiRoute.CloudPan) },
                        onTelegram = { push(UiRoute.Telegram) }, onPlugins = { push(UiRoute.Plugins) },
                        onBlocks = { push(UiRoute.Blocks) },
                        onQuickImportInterfaces = { url -> push(UiRoute.Interfaces(url)) },
                        onMusic = { openZone(RootTab.MUSIC) },
                        onHtml = { openZone(RootTab.HTML) })
                }
                route?.let { current -> key(current) {
                    DestinationScope {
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
                                        searchVm.beginSession()
                                        searchVm.updateForm(searchVm.form.value.copy(keyword = title))
                                        push(UiRoute.Search)
                                    },
                                )
                                is UiRoute.Player -> PlayerScreen(current.id, current.group, current.episode, pop)
                                is UiRoute.Interfaces -> SettingsScreen(onBack = pop, isRoot = true,
                                    onSelectSites = selectSites, onLocalManage = { push(UiRoute.Custom) },
                                    customSourceCount = localState.entries.size, initialSubscriptionUrl = current.urlDraft)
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
                                        route = null; stack = emptyList()
                                    }
                                })
                                UiRoute.Live -> LiveScreen(onBack = pop,
                                    onManageInterfaces = { push(UiRoute.Interfaces()) },
                                    onPlay = { site, vod ->
                                        SearchPlaybackTarget.offer(SourceSearchResult(vod,
                                            RecommendationSnapshot(site.id, "", site.extend, "LIVE", site)))
                                        push(UiRoute.Player(vod.vodId))
                                    })
                                UiRoute.Search -> SearchScreen(onBack = pop, vm = searchVm,
                                    onOpenSourceResult = { result -> push(UiRoute.Detail(result.vod.vodId, result)) },
                                    onStartResults = { push(UiRoute.SearchResults) },
                                    onOpenDiscover = { route = null; stack = emptyList(); tab = RootTab.RECOMMEND })
                                UiRoute.SearchResults -> SearchResultsScreen(vm = searchVm, onBack = pop,
                                    onOpenSourceResult = { result -> push(UiRoute.Detail(result.vod.vodId, result)) })
                                UiRoute.Logs -> LogScreen(pop)
                                UiRoute.Appearance -> AppearanceCenter(pop, homeVm)
                                UiRoute.HomeTheme -> AppearanceCenter(pop, homeVm)
                                UiRoute.PlaybackSettings -> PlaybackPreferencesScreen(pop)
                                UiRoute.CloudPan -> dev.yingzhou.app.ui.settings.CloudPanScreen(pop)
                                UiRoute.Telegram -> TelegramScreen(pop)
                                UiRoute.Plugins -> PluginManagerScreen(pop)
                                UiRoute.Blocks -> BlocksHubScreen(pop)
                                is UiRoute.Library -> LibraryScreen(current.tab,
                                    { source, id -> openRecorded(source, id, false) },
                                    { source, id -> openRecorded(source, id, true) }, { push(UiRoute.Interfaces()) })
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
                    tab = next
                }
            }, Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding(),
                navigationStyle, rootFive = true, hiddenRoot = hiddenNav)
        }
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
        val onPlayerRoute = route is UiRoute.Player
        val musicOrbVisible = dev.yingzhou.app.ui.floating.AudioOrbRules.visible(
            hasContent = musicState.current != null,
            inOwnZone = route == null && tab == RootTab.MUSIC,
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
                onReturnZone = { openZone(RootTab.MUSIC) },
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
                onReturnZone = {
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
                            error = e.message ?: "回阅读专区失败，请从书架重新打开"
                        }
                    }
                },
            )
        }
        }
        }
        }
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
