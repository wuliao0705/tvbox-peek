package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.*
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.data.PyShelfRules
import dev.yingzhou.app.data.PyShelfStore
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

private enum class ReaderPanel { MENU, DIRECTORY, SEARCH, TYPE, THEME, TOUCH, JUMP,
    BOOKMARKS, TEXT_SEARCH, COMFORT, CACHE }

private data class ChapterEntry(val source: String, val book: String, val group: Int, val index: Int,
    val token: String, val atEnd: Boolean) {
    fun matches(item: PlaybackItem) = source == item.sourceId && book == item.vodId &&
        group == item.groupIndex && index == item.episodeIndex && token == item.episodeToken
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceReaderScreen(rawItem: PlaybackItem, onSelect: (Int, Int) -> Unit, onBack: () -> Unit,
                       onFavorite: () -> Unit, isFavorite: Boolean) {
    val context = LocalContext.current
    // 阅读中换源后本页内部切到新源书籍（父级仍持有旧条目，选章改走内部解析）；
    // 书架迁移已在换源执行时落盘，退出再进详情即新源。
    var overrideItem by remember(rawItem.sourceId, rawItem.vodId) { mutableStateOf<PlaybackItem?>(null) }
    var overrideSourceName by remember(rawItem.sourceId, rawItem.vodId) { mutableStateOf("") }
    val item = overrideItem ?: rawItem
    val store = remember(context) { ReaderProgressStore(context) }
    val ui = remember(context) { ReaderUiPreferences(context) }
    val repo = remember { ReaderRepository() }
    var showLogin by remember(item.sourceId) { mutableStateOf(false) }
    // No loginUrl/loginUi/loginCheckJs: no account entry in the reader either.
    var sourceHasLogin by remember(item.sourceId) { mutableStateOf(false) }
    LaunchedEffect(item.sourceId) {
        if (item.sourceKind == "LEGADO") sourceHasLogin = runCatching {
            dev.yingzhou.app.reader.legado.LegadoStore.records()[item.sourceId]?.hasLogin == true
        }.getOrDefault(false)
    }
    val screenScope = rememberCoroutineScope()
    var settings by remember(item.sourceId, item.vodId) {
        val base = ui.initialSettings(store)
        mutableStateOf(if (base.sharedLayout) base else store.settingsFor(item))
    }
    val chapterCache = remember(context) { ReaderChapterCache(context) }
    val chapterLoader = remember(context) { ChapterLoader(repo, chapterCache) }
    var downloading by remember(item.identity) { mutableStateOf(false) }
    var cacheMessage by remember(item.identity) { mutableStateOf("") }
    // Keyed by book like settings: per-book layout must not inherit the previous
    // book's horizontal/vertical mode (settings reload, textPaged would not).
    var textPaged by remember(item.sourceId, item.vodId) { mutableStateOf(settings.mode.paged) }
    var zones by remember { mutableStateOf(ui.zones) }
    var speed by remember { mutableIntStateOf(ui.speed) }
    // 阅读工具：书签（按书）/ 亮度·自动翻页（全局）。替换净化已删。
    val toolsStore = remember(context) { ReaderToolsStore(context) }
    var bookmarks by remember(item.sourceId, item.vodId) { mutableStateOf(toolsStore.bookmarks(item)) }
    var comfort by remember { mutableStateOf(toolsStore.comfort) }
    var cacheStats by remember(context) { mutableStateOf(chapterCache.stats()) }
    var pendingSeek by remember(item.sourceId, item.vodId) { mutableStateOf<Float?>(null) }
    val updateZones: (List<InkAction>) -> Unit = { ui.zones = it; zones = it }
    val updateComfort: (ReaderComfortSettings) -> Unit = {
        comfort = it.normalized(); toolsStore.comfort = comfort
    }
    // 专注标尺位置：拖动中走本地状态（不每帧写盘），松手才持久化；
    // latestComfort 防手势回调拿旧 comfort 覆盖刚改的亮度/翻页设置。
    var rulerPosition by remember { mutableFloatStateOf(comfort.rulerPosition) }
    val latestComfort by rememberUpdatedState(comfort)
    // 亮度只作用于阅读页窗口，离开/改回跟随系统即恢复 -1（系统值）。
    DisposableEffect(comfort) {
        val activity = generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }
            .filterIsInstance<android.app.Activity>().firstOrNull()
        val window = activity?.window
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = ReaderComfortRules.windowBrightness(comfort)
            window.attributes = attrs
        }
        onDispose {
            if (window != null) {
                val attrs = window.attributes
                attrs.screenBrightness = -1f
                window.attributes = attrs
            }
        }
    }
    LaunchedEffect(item.sourceId, settings.theme) {
        if (item.sourceKind == "LEGADO") try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dev.yingzhou.app.reader.legado.account.ReadingAccountStore.put(item.sourceId, "__ui_dark", InkReaderRules.night(settings.theme).toString())
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { AppLog.record("阅读", "书源显示状态保存失败", "WARN", "当前排版可继续使用") }
    }
    val setMode: (Boolean) -> Unit = { textPaged = it; ui.textPaged = it }
    // Last horizontal-paged variant, restored when leaving 上下滚动 via the direction switch.
    var lastPagedMode by remember(item.sourceId, item.vodId) {
        mutableStateOf(settings.mode.takeIf { it.paged } ?: ReaderPageMode.SLIDE)
    }
    val updateSettings: (ReaderProgressStore.Settings) -> Unit = { value ->
        if (value.mode.paged) lastPagedMode = value.mode
        if (value.theme != settings.theme) {
            ui.daylight = if (InkReaderRules.night(value.theme)) settings.theme else value.theme
        }
        settings = value
        textPaged = value.mode.paged
        ui.textPaged = value.mode.paged
        store.saveFor(item, value)
    }
    val toggleTheme: () -> Unit = {
        updateSettings(settings.copy(theme = InkReaderRules.toggleTheme(settings.theme, ui.daylight)))
    }
    // 日夜一起适配：App 切到深/浅时，阅读纸色切到同预设的夜间/日间配对款；
    // 之后在阅读内手动切明暗不被立刻覆盖，下次 App 日夜变化时再同步。
    val appDark = dev.yingzhou.app.ui.LocalThemeDark.current
    LaunchedEffect(appDark) {
        if (InkReaderRules.night(settings.theme) != appDark) toggleTheme()
    }

    var pendingEntry by remember { mutableStateOf<ChapterEntry?>(null) }
    var entry by remember(item.identity) { mutableStateOf(pendingEntry?.takeIf { it.matches(item) }) }
    var retry by remember(item.identity) { mutableIntStateOf(0) }
    var effectiveItem by remember(item.identity) { mutableStateOf(item) }
    // Not keyed by retry: a failed refresh keeps the readable chapter on
    // screen instead of replacing it with a blank/error page.
    var document by remember(item.identity) { mutableStateOf<ResolvedDocument?>(null) }
    var error by remember(item.identity) { mutableStateOf<String?>(null) }
    var panel by remember(item.identity) { mutableStateOf<ReaderPanel?>(null) }
    var auto by remember(item.identity, retry) { mutableStateOf(false) }
    // Auto-scroll only exists in vertical mode; switching to horizontal paging
    // must not leave it armed (first tap would stop it instead of turning page).
    LaunchedEffect(textPaged) { if (textPaged) auto = false }
    var page by remember(item.identity, retry) { mutableIntStateOf(1) }
    var pages by remember(item.identity, retry) { mutableIntStateOf(1) }
    var progress by remember(item.identity, retry) { mutableFloatStateOf(0f) }
    var seek by remember(item.identity, retry) { mutableStateOf<Float?>(null) }
    var imageJump by remember(item.identity, retry) { mutableIntStateOf(0) }
    var textPageJump by remember(item.identity, retry) { mutableIntStateOf(0) }
    val current = document
    // 替换净化已按哥哥要求删除：正文原样显示/朗读。
    val display = current
    val listenText = (display as? ResolvedDocument.Text)?.content.orEmpty()
    var listenOffset by remember(item.identity, retry, current) {
        mutableIntStateOf(if (listenText.isNotEmpty())
            (ui.textOffset(effectiveItem) ?: 0).coerceIn(0, listenText.length) else 0)
    }
    val listenChapterKey = remember(effectiveItem.identity) { ReadingChapterIdentity.storageHash(effectiveItem) }
    if (display is ResolvedDocument.Text) {
        // 带书名/章节/定位挂会话：退出阅读页后小圆框续播与回专区靠它。
        ReaderSpeechOwner(chapterKey = listenChapterKey, text = listenText,
            bookTitle = item.title,
            chapterTitle = InkReaderRules.cleanTitle(display.title.ifBlank { item.episodeName }),
            sourceId = effectiveItem.sourceId, vodId = effectiveItem.vodId,
            groupIndex = effectiveItem.groupIndex,
            episodeIndex = effectiveItem.episodeIndex)
    }
    val loading = current == null && error == null
    val images = current is ResolvedDocument.Images || (current == null && ReaderProtocol.kind(item) == ContentKind.IMAGES)
    val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: 0
    // 本地文件路径不露出：漫画 py 章名/源名可能是 /data/user/0/... 路径，显示层一律挡掉。
    val chapter = InkReaderRules.cleanTitle(current?.title.orEmpty().ifBlank { item.episodeName })
        .takeUnless { it.contains("/data/") || it.startsWith("/") } ?: ""
    val dismiss: () -> Unit = { panel = null }
    val directory: (Boolean) -> Unit = { search ->
        auto = false
        panel = if (search) ReaderPanel.SEARCH else ReaderPanel.DIRECTORY
    }
    val reload: () -> Unit = {
        // Refreshing an open chapter resumes the flushed position, not its original entry edge.
        if (current != null) entry = null
        dismiss()
        retry++
    }
    val select: (Int, Int, Boolean) -> Unit = { group, index, end ->
        val episode = item.groups.getOrNull(group)?.episodes?.getOrNull(index)
        if (episode != null) {
            auto = false
            dismiss()
            if (group != item.groupIndex || index != item.episodeIndex) {
                pendingEntry = ChapterEntry(item.sourceId, item.vodId, group, index, episode.url, end)
                if (overrideItem == null) onSelect(group, index)
                else {
                    // 换源后的选章在本页解析目标章（父级条目还是旧源，不能走 onSelect）。
                    val base = item
                    screenScope.launch {
                        try {
                            val key = if (base.pythonPath.isNotBlank() || base.sourceKind == "JAR")
                                dev.yingzhou.app.player.PlaybackSource.newKey(base.sourceKind)
                            else base.sourceKey
                            val data = kotlinx.coroutines.withTimeoutOrNull(60_000) {
                                dev.yingzhou.app.player.PlaybackSource.resolve(base.sourceId,
                                    base.sourceExtend, base.groups.getOrNull(group)?.name.orEmpty(),
                                    episode.url, key, base.pythonPath, base.subscriptionSite,
                                    base.sourceKind, base.vodId)
                            } ?: throw IllegalStateException("timeout")
                            overrideItem = base.copy(groupIndex = group, episodeIndex = index,
                                episodeToken = episode.url, episodeName = episode.name,
                                data = data, sourceKey = key)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { cacheMessage = "目标章解析失败，已留在当前章，可重试" }
                    }
                }
            } else if (error != null) reload()
        }
    }
    val previous: () -> Unit = { select(item.groupIndex, item.episodeIndex - 1, true) }
    val next: () -> Unit = { select(item.groupIndex, item.episodeIndex + 1, false) }
    val sourceName = overrideSourceName.ifBlank {
        item.sourceExtend.substringAfter('|', "").ifBlank {
            if (item.sourceKind == "LEGADO") "书源" else item.sourceId.removePrefix("py:").substringBefore(':')
        }
    }.takeUnless { it.contains("/data/") || it.startsWith("/") || it.contains("://") }
        ?: "书源"
    fun chapterItem(index: Int): PlaybackItem? {
        val episode = item.groups.getOrNull(item.groupIndex)?.episodes?.getOrNull(index) ?: return null
        return item.copy(episodeIndex = index, episodeToken = episode.url, episodeName = episode.name)
    }
    suspend fun cacheChapter(index: Int): Boolean {
        val target = chapterItem(index) ?: return false
        if (chapterCache.has(target)) return true
        return try {
            val resolved = repo.refresh(target)
            chapterCache.write(target, repo.load(resolved)); true
        } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
    }
    val actionPage by dev.yingzhou.app.reader.legado.account.ReadingActions.page.collectAsState()
    LaunchedEffect(document, item.identity, actionPage == null) {
        // Legado 式相邻预加载窗口：下1>上1>下2>下3，并发封顶，失败静默。
        // Delay briefly and never start while a source panel is open, so an
        // immediate tap on a 段评气泡/本章说卡 wins the source gate.
        if (document != null && actionPage == null) {
            delay(900)
            chapterLoader.preload(item) { chapterItem(it) }
        }
    }
    // Source asked for a content refresh (appearance cards, login saved):
    // reload once the panel closes instead of leaving stale bubbles/cards.
    val contentRefresh by dev.yingzhou.app.reader.legado.account.ReadingActions.contentRefresh.collectAsState()
    var handledContentRefresh by remember(item.identity) {
        mutableLongStateOf(dev.yingzhou.app.reader.legado.account.ReadingActions.contentRefresh.value)
    }
    LaunchedEffect(contentRefresh, actionPage, document) {
        if (ReaderUpgradeRules.shouldRefreshChapter(handledContentRefresh, contentRefresh,
                dev.yingzhou.app.reader.legado.account.ReadingActions.contentRefreshSource,
                item.sourceId, actionPage != null, document != null)) {
            handledContentRefresh = contentRefresh
            reload()
        }
    }
    val download: () -> Unit = {
        if (!downloading) {
            downloading = true; cacheMessage = ""
            screenScope.launch {
                val done = chapterLoader.download(item, 10) { chapterItem(it) }
                downloading = false
                cacheStats = chapterCache.stats()
                cacheMessage = "已缓存 $done 章（本机共 ${chapterCache.count()} 章）"
            }
        }
    }
    val menu: () -> Unit = {
        auto = false
        panel = if (panel == ReaderPanel.MENU) null else ReaderPanel.MENU
    }
    val type: () -> Unit = { auto = false; panel = ReaderPanel.TYPE }
    val action: (InkAction) -> Unit = {
        when (it) {
            InkAction.MENU -> menu()
            InkAction.DIRECTORY -> directory(false)
            InkAction.PREV_CHAPTER -> previous()
            InkAction.NEXT_CHAPTER -> next()
            InkAction.NIGHT -> toggleTheme()
            InkAction.TYPE -> type()
            InkAction.PREV, InkAction.NEXT -> Unit // Page movement belongs to ReaderTextPages.
        }
    }
    // 自动翻页（左右翻页模式）：每页停留设定秒数，末页进下一章；开菜单/切滚动即停。
    LaunchedEffect(comfort.autoFlipEnabled, comfort.autoFlipSeconds, textPaged, page, pages, panel, item.identity) {
        if (comfort.autoFlipEnabled && textPaged && panel == null && display is ResolvedDocument.Text) {
            delay(comfort.autoFlipSeconds * 1000L)
            when (val step = ReaderComfortRules.autoFlipStep(comfort, textPaged, page, pages)) {
                is ReaderComfortRules.AutoFlipStep.Seek -> seek = step.fraction
                ReaderComfortRules.AutoFlipStep.NextChapter -> next()
                ReaderComfortRules.AutoFlipStep.None -> Unit
            }
        }
    }
    // 书签跨章跳转：新章正文到达后按比例落点。
    LaunchedEffect(document, pendingSeek) {
        val target = pendingSeek
        if (target != null && document is ResolvedDocument.Text) {
            seek = target
            pendingSeek = null
        } else if (target != null && document is ResolvedDocument.Images) {
            // 漫画书签跨话落点：按比例换算页码。document 是委托属性
            // 不能智能转换，先捕获本地值再读 pages。
            val imageDocument = document as ResolvedDocument.Images
            imageJump = 1 + (target * (imageDocument.pages.size - 1).coerceAtLeast(0)).roundToInt()
            pendingSeek = null
        }
    }
    // 音量键翻页落 py 小说/漫画（同阅读专区口径）：音量-下一页、音量+上一页；
    // 菜单/面板开着、未加载完、开关关时不拦截，音量键照常调音量。
    val volumeTurn by rememberUpdatedState<(Int) -> Boolean>({ direction ->
        when {
            !comfort.volumeKeyPage || panel != null || document == null -> false
            direction > 0 && page >= pages ->
                if (item.episodeIndex + 1 < count) { next(); true } else false
            direction < 0 && page <= 1 ->
                if (item.episodeIndex > 0) { previous(); true } else false
            display is ResolvedDocument.Images -> { imageJump = page + direction; true }
            display is ResolvedDocument.Text -> { textPageJump = page + direction; true }
            else -> false
        }
    })
    DisposableEffect(Unit) {
        val handler: (Int) -> Boolean = { volumeTurn(it) }
        VolumeKeyPageBus.register(handler)
        onDispose { VolumeKeyPageBus.unregister(handler) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { auto = false }
    // 退出试读提示：以退出当刻查书架为准（中途已加入不再提示），没读过不提示。
    val shelfStore = remember(context) { ReadingShelfStore.get(context) }
    val shelfState by shelfStore.state.collectAsState()
    var exitPrompt by remember(item.sourceId, item.vodId) { mutableStateOf(false) }
    var exitPrompted by remember(item.sourceId, item.vodId) { mutableStateOf(false) }
    var exitBusy by remember { mutableStateOf(false) }
    // py 小说/漫画（非 LEGADO 书源）书架是 PyShelfStore，与详情顶部
    // 「加入书架」同一存储；LEGADO 阅读专区才是 ReadingShelfStore。
    // 此前退出弹窗恒写阅读书架，py 书选了加入却不进 书阁。
    val isPyBook = item.sourceKind != "LEGADO"
    val pyShelfStore = remember(context) { PyShelfStore.get(context) }
    val requestExit: () -> Unit = {
        val presence = if (isPyBook) TrialReadRules.presence(true,
            runCatching { pyShelfStore.contains(item.sourceId, item.vodId) }
                .getOrDefault(false))
        else TrialReadRules.presence(shelfState.loaded,
            shelfState.books.any { it.origin.sourceId == item.sourceId && it.vod.vodId == item.vodId })
        if (TrialReadRules.exitDecision(presence, document != null, exitPrompted) ==
            TrialReadRules.ExitDecision.PROMPT_ADD_TO_SHELF) exitPrompt = true
        else onBack()
    }
    BackHandler {
        when {
            auto -> auto = false
            panel != null -> dismiss()
            else -> requestExit()
        }
    }
    LaunchedEffect(item.identity, retry) {
        pendingEntry = null
        try {
            val resolved = if (retry > 0) repo.refresh(item) else item
            val loaded = chapterLoader.load(resolved, forceRefresh = retry > 0)
            // Keep the load cancellable while waiting for the shelf. Never launch a detached write
            // that could later overwrite a newer chapter or show a chapter whose write was cancelled.
            currentCoroutineContext().ensureActive()
            try {
                ReadingShelfStore.get(context).recordReading(resolved,
                    if (resolved.sourceKind == "LEGADO") resolved.sourceExtend.substringAfter('|', "") else "")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { AppLog.record("阅读", "书架进度保存失败", "ERROR", detail = e.javaClass.simpleName) }
            currentCoroutineContext().ensureActive()
            // Each chapter owns its position. Unread chapters already default to zero;
            // directory selection must preserve saved plain/rich/image positions.
            effectiveItem = resolved
            document = loaded
            error = null
        } catch (e: CancellationException) { throw e }
        catch (e: ReaderException) {
            if (document == null) error = e.message ?: "内容加载失败，请重试"
            else cacheMessage = "刷新失败，已保留当前章节，可稍后重试"
        }
        catch (e: Exception) {
            if (document != null) {
                cacheMessage = "刷新失败，已保留当前章节，可稍后重试"
            } else {
                // Surface the source/runtime diagnosis (付费/登录/未取得正文/HTTP…)
                // instead of a generic blank failure; strip URLs/tokens.
                val msg = e.message.orEmpty().trim()
                error = if (msg.length in 1..220 &&
                    !msg.contains(Regex("(?i)(https?://|cookie|authorization|source-library)")))
                    msg else "阅读内容暂时不可用，请重试"
            }
        }
    }
    val palette = readerPalette(if (images) -1 else settings.theme)
    MaterialTheme(colorScheme = palette) {
        // Solid paper background only: wallpaper display is disabled app-wide.
        Surface(Modifier.fillMaxSize(), color = palette.background, contentColor = palette.onBackground) {
            // Archive 满屏阅读：纸面铺满含状态栏区，章名只在正文页眉/点按菜单里，
            // 不再常驻 48dp 章节头行把正文挤下去；正文与菜单避让状态栏/挖孔
            // （safeDrawing 顶部+横向，横屏挖孔在侧边），底部保留导航栏避让。
            // 分页视口在避让后的 Box 内实测，预算与渲染区同源。
            Box(Modifier.fillMaxSize().inkPaper(!images && settings.theme in setOf(3, 6, 8, 9, 10, 11))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (display) {
                            null -> Column(Modifier.align(Alignment.Center).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (loading) {
                                    CircularProgressIndicator()
                                    Spacer(Modifier.height(16.dp))
                                    Text(if (images) "正在加载图片目录…" else "正在加载章节…")
                                } else {
                                    Text(error.orEmpty())
                                    val failKind = LegadoLoadRules.classify(error)
                                    Text(LegadoLoadRules.advice(failKind, item.groups.size > 1),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.onSurfaceVariant)
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = reload) { Text(if (images) "重试本话" else "重试本章") }
                                    if (failKind == LoadFailureKind.AUTH && item.sourceKind == "LEGADO") {
                                        TextButton(onClick = { showLogin = true }) { Text("重新登录") }
                                    }
                                    LegadoLoadRules.failoverTarget(
                                        item.groups.map { it.episodes.size },
                                        item.groupIndex, item.episodeIndex)?.let { (group, index) ->
                                        TextButton(onClick = { select(group, index, false) }) {
                                            Text("换线重试（${item.groups[group].name}）")
                                        }
                                    }
                                    TextButton(onClick = { directory(false) }) { Text("打开目录") }
                                }
                            }
                            is ResolvedDocument.Text -> key(item.identity) {
                                val richCandidate = effectiveItem.sourceKind == "LEGADO" && effectiveItem.data.html.isNotBlank() &&
                                    (effectiveItem.data.actions.isNotBlank() && effectiveItem.data.actions != "[]" ||
                                        effectiveItem.data.html.contains("<img", ignoreCase = true) || effectiveItem.data.html.contains("@onclick:"))
                                // Rich markup that fails to prepare or yields no visible
                                // text must fall back to plain text, never white-screen.
                                val rich = richCandidate && remember(effectiveItem.identity, effectiveItem.data.html, effectiveItem.data.actions) {
                                    runCatching {
                                        dev.yingzhou.app.reader.ReaderRichMarkup.prepare(
                                            effectiveItem.data.html, effectiveItem.data.actions,
                                            dev.yingzhou.app.reader.ReaderRichMarkup.chapterBaseUrl(effectiveItem))
                                    }.getOrNull()?.let { it.textLength > 0 || it.images.isNotEmpty() } == true
                                }
                                if (rich) ReaderRichPages(item = effectiveItem, settings = settings, paged = textPaged,
                                    auto = auto, speed = speed, zones = zones, onAction = action,
                                    onPreviousChapter = previous, onNextChapter = next,
                                    onProgress = { p, total, fraction -> page = p; pages = total; progress = fraction },
                                    seekFraction = seek, onSeekHandled = { seek = null },
                                    pageJump = textPageJump, onPageJumpHandled = { textPageJump = 0 }, onStop = { auto = false },
                                    ui = ui, repo = repo, entryAtEnd = entry?.atEnd == true, incomplete = display.incomplete)
                                else ReaderTextPages(item = effectiveItem, document = display, settings = settings,
                                    store = store, ui = ui, paged = textPaged, entryAtEnd = entry?.atEnd == true,
                                    zones = zones, onAction = action, auto = auto, speed = speed, onStop = { auto = false },
                                    onPreviousChapter = previous, onNextChapter = next,
                                    onProgress = { p, total, fraction -> page = p; pages = total; progress = fraction },
                                    seekFraction = seek, onSeekHandled = { seek = null },
                                    onOffset = { listenOffset = it.coerceIn(0, listenText.length) },
                                    pageJump = textPageJump, onPageJumpHandled = { textPageJump = 0 })
                            }
                            is ResolvedDocument.Images -> key(item.identity) {
                                ReaderImagePages(item = effectiveItem, document = display, settings = settings,
                                    store = store, repo = repo, entryAtEnd = entry?.atEnd == true,
                                    controlsVisible = panel != null, onToggleControls = menu,
                                    onPreviousChapter = previous, onNextChapter = next,
                                    onProgress = { p, total ->
                                        page = p; pages = total
                                        progress = if (total > 1) (p - 1f) / (total - 1) else 0f
                                    }, jumpPage = imageJump, onJumpHandled = { imageJump = 0 })
                            }
                        }
                    }
                }
                // 专注标尺（Moon+ 式）：正文之上的半透明高亮带，默认关；
                // 只占带本身的竖拖，点按翻页/菜单区不受影响，菜单打开时隐藏。
                if (panel == null && ReadingRulerRules.shouldShow(
                        comfort.rulerEnabled, display is ResolvedDocument.Text)) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val density = LocalDensity.current
                        val viewportPx = with(density) { maxHeight.toPx() }
                        val bandPx = with(density) { comfort.rulerHeightDp.dp.toPx() }
                        val topPx = ReadingRulerRules.bandTopPx(
                            rulerPosition, bandPx, viewportPx)
                        Box(Modifier.fillMaxWidth()
                            .height(comfort.rulerHeightDp.dp)
                            .offset { IntOffset(0, topPx.roundToInt()) }
                            .background(palette.primary.copy(alpha = 0.16f))
                            .semantics { contentDescription = "专注标尺，上下拖动定位" }
                            .pointerInput(viewportPx) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        updateComfort(latestComfort.copy(
                                            rulerPosition = rulerPosition))
                                    },
                                    onDragCancel = {
                                        updateComfort(latestComfort.copy(
                                            rulerPosition = rulerPosition))
                                    },
                                ) { change, dragAmount ->
                                    change.consume()
                                    rulerPosition = ReadingRulerRules.draggedPosition(
                                        rulerPosition, dragAmount, viewportPx)
                                }
                            }) {
                            Box(Modifier.fillMaxWidth().height(1.dp)
                                .align(Alignment.TopCenter)
                                .background(palette.primary.copy(alpha = 0.45f)))
                            Box(Modifier.fillMaxWidth().height(1.dp)
                                .align(Alignment.BottomCenter)
                                .background(palette.primary.copy(alpha = 0.45f)))
                            // 右侧拖柄：提示可拖，不单独占触摸（整带可拖）。
                            Box(Modifier.align(Alignment.CenterEnd)
                                .padding(end = 10.dp)
                                .size(width = 28.dp, height = 5.dp)
                                .background(palette.primary.copy(alpha = 0.55f),
                                    RoundedCornerShape(3.dp)))
                        }
                    }
                }
                if (panel == ReaderPanel.MENU || current == null) {
                    if (current != null) Box(Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = "收起菜单", onClick = dismiss))
                    Column(Modifier.fillMaxSize()) {
                        InkTopBar(title = item.title, chapter = chapter, back = requestExit, reload = reload,
                            loading = loading, directory = { directory(false) }, modifier = Modifier,
                            sourceName = sourceName,
                            groups = item.groups.map { it.name }, groupIndex = item.groupIndex,
                            switchGroup = { group ->
                                val target = item.episodeIndex.coerceAtMost(
                                    (item.groups.getOrNull(group)?.episodes?.size ?: 1) - 1).coerceAtLeast(0)
                                select(group, target, false)
                            },
                            account = if (item.sourceKind == "LEGADO" && sourceHasLogin)
                                ({ showLogin = true }) else null)
                        if (current != null) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                                InkBottomBar(images = images, index = item.episodeIndex, count = count,
                                    page = page, pages = pages, progress = progress, paged = textPaged,
                                    night = InkReaderRules.night(settings.theme), favorite = isFavorite && overrideItem == null,
                                    fontSize = settings.size, onFontSize = { updateSettings(settings.copy(size = it)) },
                                    previous = previous, select = { select(item.groupIndex, it, false) },
                                    seek = {
                                        if (images) imageJump = 1 + (it * (pages - 1)).roundToInt() else seek = it
                                        dismiss()
                                    }, directory = directory, theme = toggleTheme,
                                    auto = { if (auto) auto = false else { setMode(false); updateSettings(settings.copy(pageMode = ReaderPageMode.SCROLL.name)); dismiss(); auto = true } },
                                    autoActive = auto,
                                    type = type, config = { auto = false; panel = ReaderPanel.THEME },
                                    touch = { auto = false; panel = ReaderPanel.TOUCH },
                                    // Persist pageMode (not just the transient textPaged flag) so the
                                    // panel chips, bottom-bar switch and next launch all agree;
                                    // anchor offset is kept by ReaderTextPages/RichPages reflow.
                                    switchMode = {
                                        val target = ReaderUpgradeRules.toggledMode(settings.mode, lastPagedMode)
                                        updateSettings(settings.copy(pageMode = target.name))
                                        dismiss()
                                    }, star = { if (overrideItem == null) onFavorite() },
                                    jump = { panel = ReaderPanel.JUMP },
                                    bookmarks = { auto = false; panel = ReaderPanel.BOOKMARKS },
                                    bookmarkCount = bookmarks.size,
                                    searchText = { auto = false; panel = ReaderPanel.TEXT_SEARCH },
                                    comfort = { auto = false; panel = ReaderPanel.COMFORT },
                                    download = download, downloading = downloading,
                                    cacheManage = { auto = false; cacheStats = chapterCache.stats(); panel = ReaderPanel.CACHE },
                                    account = if (item.sourceKind == "LEGADO" && sourceHasLogin)
                                        ({ showLogin = true }) else null,
                                    reload = reload,
                                    listen = if (display is ResolvedDocument.Text) ({
                                        ReaderListenTool(text = listenText, offset = listenOffset,
                                            chapterKey = listenChapterKey, onOffset = { offset ->
                                                auto = false
                                                listenOffset = offset.coerceIn(0, listenText.length)
                                                if (listenText.isNotEmpty())
                                                    seek = listenOffset.toFloat() / listenText.length
                                            })
                                    }) else null,
                                    modifier = Modifier)
                            }
                        }
                    }
                }
            }
            if (panel == ReaderPanel.DIRECTORY || panel == ReaderPanel.SEARCH) {
                ReaderSectionDrawer(item = item, images = images, focusSearch = panel == ReaderPanel.SEARCH,
                    dismiss = dismiss, select = { group, index -> select(group, index, false) })
            }
        }
        if (panel == ReaderPanel.TYPE || panel == ReaderPanel.THEME || panel == ReaderPanel.TOUCH ||
            panel == ReaderPanel.BOOKMARKS ||
            panel == ReaderPanel.TEXT_SEARCH || panel == ReaderPanel.COMFORT || panel == ReaderPanel.CACHE) {
            YzBottomSheet(onDismissRequest = dismiss, containerColor = palette.surface,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                when (panel) {
                    ReaderPanel.TOUCH -> InkTouchSettings(zones = zones, speed = speed,
                        update = updateZones, setSpeed = { ui.speed = it; speed = it })
                    ReaderPanel.BOOKMARKS -> ReaderBookmarkPanel(
                        bookmarks = bookmarks, currentChapterTitle = chapter,
                        canAdd = display != null,
                        onAdd = { note ->
                            val bookmark = if (images) ReaderBookmark(
                                id = "bm-${System.currentTimeMillis()}",
                                groupIndex = item.groupIndex, episodeIndex = item.episodeIndex,
                                chapterTitle = chapter, offset = page,
                                fraction = progress.coerceIn(0f, 1f),
                                excerpt = "第 $page / $pages 页",
                                note = note.trim().take(200),
                                createdAt = System.currentTimeMillis())
                            else BookmarkRules.create(
                                id = "bm-${System.currentTimeMillis()}",
                                groupIndex = item.groupIndex, episodeIndex = item.episodeIndex,
                                chapterTitle = chapter, text = listenText, offset = listenOffset,
                                note = note, createdAt = System.currentTimeMillis())
                            bookmarks = BookmarkRules.add(bookmarks, bookmark)
                            toolsStore.saveBookmarks(item, bookmarks)
                        },
                        onJump = { bookmark ->
                            dismiss()
                            if (bookmark.groupIndex == item.groupIndex &&
                                bookmark.episodeIndex == item.episodeIndex) {
                                if (images) imageJump =
                                    1 + (bookmark.fraction * (pages - 1).coerceAtLeast(0)).roundToInt()
                                else seek = bookmark.fraction
                            }
                            else {
                                pendingSeek = bookmark.fraction
                                select(bookmark.groupIndex, bookmark.episodeIndex, false)
                            }
                        },
                        onRemove = { bookmark ->
                            bookmarks = BookmarkRules.remove(bookmarks, bookmark.id)
                            toolsStore.saveBookmarks(item, bookmarks)
                        },
                        onClose = dismiss)
                    ReaderPanel.TEXT_SEARCH -> ReaderTextSearchPanel(
                        chapterText = listenText, chapterTitle = chapter,
                        groupTitles = item.groups.map { group -> group.episodes.map { it.name } },
                        onJumpOffset = { offset ->
                            seek = ReaderSearchRules.fraction(offset, listenText.length); dismiss()
                        },
                        onJumpChapter = { group, index -> select(group, index, false) },
                        onClose = dismiss,
                        chapterCount = count, currentChapterIndex = item.episodeIndex,
                        chapterTitleAt = { index ->
                            item.groups.getOrNull(item.groupIndex)?.episodes?.getOrNull(index)?.name.orEmpty() },
                        cachedChapters = {
                            withContext(Dispatchers.IO) {
                                (0 until count).filter { index ->
                                    chapterItem(index)?.let { chapterCache.has(it) } == true
                                }.toSet()
                            }
                        },
                        loadChapterText = { index ->
                            if (index == item.episodeIndex) listenText.ifBlank { null }
                            else chapterItem(index)?.let { target ->
                                (chapterLoader.load(target,
                                    forceRefresh = !chapterCache.has(target))
                                    as? ResolvedDocument.Text)?.content
                            }
                        },
                        onJumpWholeHit = { index, fraction ->
                            if (index == item.episodeIndex) { seek = fraction; dismiss() }
                            else { pendingSeek = fraction; select(item.groupIndex, index, false) }
                        })
                    ReaderPanel.COMFORT -> ReaderComfortPanel(
                        comfort = comfort, zones = zones,
                        onComfort = updateComfort, onZones = updateZones,
                        onOpenTouch = { panel = ReaderPanel.TOUCH },
                        onClose = dismiss)
                    ReaderPanel.CACHE -> ReaderCachePanel(
                        stats = cacheStats, downloading = downloading,
                        onDownload = download,
                        onCleanup = { keep ->
                            screenScope.launch {
                                val removed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    chapterCache.cleanup(keep)
                                }
                                cacheStats = chapterCache.stats()
                                cacheMessage = "已清理 $removed 章旧缓存（保留最近 $keep 章）"
                            }
                        },
                        onClearAll = {
                            screenScope.launch {
                                val removed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    chapterCache.clear()
                                }
                                cacheStats = chapterCache.stats()
                                cacheMessage = "已清空 $removed 个缓存文件"
                            }
                        },
                        onClose = dismiss)
                    ReaderPanel.TYPE -> ReaderTypesettingPanel(settings = settings, images = images,
                        textPaged = textPaged, onTextMode = setMode, onChange = updateSettings, onClose = dismiss)
                    else -> ReaderThemePanel(settings = settings, onChange = updateSettings)
                }
            }
        }
        if (exitPrompt) AlertDialog(onDismissRequest = { exitPrompt = false },
            title = { Text("加入书架？") },
            text = { Text("「${item.title}」还没加入书架。加入后保存当前进度，下次从书架继续；不保存退出则不留书架记录。") },
            confirmButton = { TextButton(enabled = !exitBusy, onClick = {
                exitBusy = true
                screenScope.launch {
                    try {
                        if (isPyBook) {
                            // 与详情顶部同一路径写 书阁，并带当前章节进度；
                            // add 对已在架保留旧进度，故再 recordProgress 覆盖到当前章。
                            withContext(Dispatchers.IO) {
                                pyShelfStore.add(PyShelfStore.Entry(
                                    sourceId = item.sourceId, vodId = item.vodId,
                                    title = item.title, pic = item.vod.vodPic,
                                    remarks = item.vod.vodRemarks,
                                    typeName = item.vod.typeName,
                                    kind = if (ReaderProtocol.kind(item) ==
                                        ContentKind.TEXT) PyShelfRules.KIND_NOVEL
                                        else PyShelfRules.KIND_COMIC,
                                    groupIndex = item.groupIndex,
                                    episodeIndex = item.episodeIndex,
                                    episodeName = chapter))
                                pyShelfStore.recordProgress(item.sourceId, item.vodId,
                                    item.groupIndex, item.episodeIndex, chapter)
                                check(pyShelfStore.contains(item.sourceId, item.vodId)) {
                                    "书阁写入后未查到" }
                            }
                        } else {
                            shelfStore.add(SourceSearchResult(item.vod,
                                RecommendationSnapshot.from(item)), sourceName)
                            runCatching { shelfStore.recordReading(item, sourceName) }
                        }
                        exitPrompt = false; exitPrompted = true; onBack()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { cacheMessage = "加入书架失败，可重试或不保存退出" }
                    finally { exitBusy = false }
                }
            }) { Text(if (exitBusy) "正在保存" else "加入书架") } },
            dismissButton = {
                Row {
                    TextButton(enabled = !exitBusy, onClick = { exitPrompt = false }) { Text("继续阅读") }
                    TextButton(enabled = !exitBusy, onClick = {
                        exitPrompt = false; exitPrompted = true; onBack()
                    }) { Text("不保存退出") }
                }
            })
        if (cacheMessage.isNotBlank()) AlertDialog(onDismissRequest = { cacheMessage = "" },
            text = { Text(cacheMessage) },
            confirmButton = { TextButton(onClick = { cacheMessage = "" }) { Text("确定") } })
        if (showLogin) ReadingLoginDialog(item.sourceId, item.sourceExtend.substringAfter('|', "当前书源")) { showLogin = false }
        if (panel == ReaderPanel.JUMP) {
            var number by remember { mutableStateOf(page.toString()) }
            AlertDialog(onDismissRequest = dismiss, title = { Text("跳到图片") }, text = {
                OutlinedTextField(number, { number = it.filter(Char::isDigit).take(5) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), label = { Text("1–$pages") })
            }, confirmButton = { TextButton(onClick = {
                imageJump = (number.toIntOrNull() ?: page).coerceIn(1, pages)
                dismiss()
            }) { Text("前往") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
        }
    }
}
