package dev.yingzhou.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.*
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.ui.appearance.AppWallpaper
import dev.yingzhou.app.ui.appearance.LocalWallpaperActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

private enum class ReaderPanel { MENU, DIRECTORY, SEARCH, TYPE, THEME, TOUCH, JUMP, INTERACTION }

private data class ChapterEntry(val source: String, val book: String, val group: Int, val index: Int,
    val token: String, val atEnd: Boolean) {
    fun matches(item: PlaybackItem) = source == item.sourceId && book == item.vodId &&
        group == item.groupIndex && index == item.episodeIndex && token == item.episodeToken
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceReaderScreen(item: PlaybackItem, onSelect: (Int, Int) -> Unit, onBack: () -> Unit,
                       onFavorite: () -> Unit, isFavorite: Boolean) {
    val context = LocalContext.current
    val appearance = remember(context) { dev.yingzhou.app.ui.appearance.AppearanceStore.get(context) }
    val appearanceState by appearance.state.collectAsState()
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
    val current = document
    val listenText = (current as? ResolvedDocument.Text)?.content.orEmpty()
    var listenOffset by remember(item.identity, retry, current) {
        mutableIntStateOf(if (listenText.isNotEmpty())
            (ui.textOffset(effectiveItem) ?: 0).coerceIn(0, listenText.length) else 0)
    }
    val listenChapterKey = remember(effectiveItem.identity) { ReadingChapterIdentity.storageHash(effectiveItem) }
    if (current is ResolvedDocument.Text) {
        // 带书名/章节/定位挂会话：退出阅读页后小圆框续播与回专区靠它。
        ReaderSpeechOwner(chapterKey = listenChapterKey, text = listenText,
            bookTitle = item.title,
            chapterTitle = current.title.ifBlank { item.episodeName },
            sourceId = effectiveItem.sourceId, vodId = effectiveItem.vodId,
            groupIndex = effectiveItem.groupIndex,
            episodeIndex = effectiveItem.episodeIndex)
    }
    val loading = current == null && error == null
    val images = current is ResolvedDocument.Images || (current == null && ReaderProtocol.kind(item) == ContentKind.IMAGES)
    val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: 0
    val chapter = current?.title.orEmpty().ifBlank { item.episodeName }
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
                onSelect(group, index)
            } else if (error != null) reload()
        }
    }
    val previous: () -> Unit = { select(item.groupIndex, item.episodeIndex - 1, true) }
    val next: () -> Unit = { select(item.groupIndex, item.episodeIndex + 1, false) }
    val sourceName = item.sourceExtend.substringAfter('|', "").ifBlank {
        if (item.sourceKind == "LEGADO") "书源" else item.sourceId.removePrefix("py:").substringBefore(':')
    }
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
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { auto = false }
    BackHandler {
        when {
            auto -> auto = false
            panel != null -> dismiss()
            else -> onBack()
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
    val wallpaperAvailable = !images && appearanceState.activeWallpaperPath != null
    var useWallpaper by remember { mutableStateOf(ui.useAppWallpaper) }
    MaterialTheme(colorScheme = palette) {
        Surface(Modifier.fillMaxSize(), color = palette.background, contentColor = palette.onBackground) {
            if (wallpaperAvailable && useWallpaper) {
                AppWallpaper(Modifier.fillMaxSize(), pageSurface = palette.background)
                val opacity = if (InkReaderRules.night(settings.theme)) .55f else .48f
                Box(Modifier.fillMaxSize().background(palette.background.copy(alpha = opacity)))
            }
            Box(Modifier.fillMaxSize().inkPaper(!images && settings.theme in setOf(3, 6, 8, 9, 10, 11)).statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    if (!images) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(chapter, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            color = palette.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (sourceHasLogin) IconButton(onClick = { showLogin = true }) {
                            Icon(dev.yingzhou.app.ui.appGlyph("user"), "账号与阅读设置", Modifier.size(20.dp))
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        when (current) {
                            null -> Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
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
                                    seekFraction = seek, onSeekHandled = { seek = null }, onStop = { auto = false },
                                    ui = ui, repo = repo, entryAtEnd = entry?.atEnd == true, incomplete = current.incomplete)
                                else ReaderTextPages(item = effectiveItem, document = current, settings = settings,
                                    store = store, ui = ui, paged = textPaged, entryAtEnd = entry?.atEnd == true,
                                    zones = zones, onAction = action, auto = auto, speed = speed, onStop = { auto = false },
                                    onPreviousChapter = previous, onNextChapter = next,
                                    onProgress = { p, total, fraction -> page = p; pages = total; progress = fraction },
                                    seekFraction = seek, onSeekHandled = { seek = null },
                                    onOffset = { listenOffset = it.coerceIn(0, listenText.length) })
                            }
                            is ResolvedDocument.Images -> key(item.identity) {
                                ReaderImagePages(item = effectiveItem, document = current, settings = settings,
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
                if (panel == ReaderPanel.MENU || current == null) {
                    if (current != null) Box(Modifier.fillMaxSize().clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = "收起菜单", onClick = dismiss))
                    Column(Modifier.fillMaxSize()) {
                        InkTopBar(title = item.title, chapter = chapter, back = onBack, reload = reload,
                            loading = loading, directory = { directory(false) }, modifier = Modifier,
                            sourceName = sourceName,
                            groups = item.groups.map { it.name }, groupIndex = item.groupIndex,
                            switchGroup = { group ->
                                val target = item.episodeIndex.coerceAtMost(
                                    (item.groups.getOrNull(group)?.episodes?.size ?: 1) - 1).coerceAtLeast(0)
                                select(group, target, false)
                            },
                            download = download, downloading = downloading,
                            favorite = isFavorite, star = onFavorite,
                            touch = { auto = false; panel = ReaderPanel.TOUCH },
                            account = if (item.sourceKind == "LEGADO") ({ showLogin = true }) else null,
                            interaction = { auto = false; panel = ReaderPanel.INTERACTION })
                        if (current != null) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                                InkBottomBar(images = images, index = item.episodeIndex, count = count,
                                    page = page, pages = pages, progress = progress, paged = textPaged,
                                    night = InkReaderRules.night(settings.theme), favorite = isFavorite,
                                    fontSize = settings.size, onFontSize = { updateSettings(settings.copy(size = it)) },
                                    previous = previous, select = { select(item.groupIndex, it, false) },
                                    seek = {
                                        if (images) imageJump = 1 + (it * (pages - 1)).roundToInt() else seek = it
                                        dismiss()
                                    }, directory = directory, theme = toggleTheme,
                                    auto = { if (auto) auto = false else { setMode(false); updateSettings(settings.copy(pageMode = ReaderPageMode.SCROLL.name)); dismiss(); auto = true } },
                                    autoActive = auto, settings = { auto = false; panel = ReaderPanel.TOUCH },
                                    type = type, config = { auto = false; panel = ReaderPanel.THEME },
                                    touch = { auto = false; panel = ReaderPanel.TOUCH },
                                    // Persist pageMode (not just the transient textPaged flag) so the
                                    // panel chips, bottom-bar switch and next launch all agree;
                                    // anchor offset is kept by ReaderTextPages/RichPages reflow.
                                    switchMode = {
                                        val target = ReaderUpgradeRules.toggledMode(settings.mode, lastPagedMode)
                                        updateSettings(settings.copy(pageMode = target.name))
                                        dismiss()
                                    }, star = onFavorite,
                                    jump = { panel = ReaderPanel.JUMP },
                                    listen = if (current is ResolvedDocument.Text) ({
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
        if (panel == ReaderPanel.TYPE || panel == ReaderPanel.THEME || panel == ReaderPanel.TOUCH) {
            ModalBottomSheet(onDismissRequest = dismiss, containerColor = palette.surface,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                when (panel) {
                    ReaderPanel.TOUCH -> InkTouchSettings(zones = zones, speed = speed,
                        update = { ui.zones = it; zones = it }, setSpeed = { ui.speed = it; speed = it })
                    ReaderPanel.TYPE -> ReaderTypesettingPanel(settings = settings, images = images,
                        textPaged = textPaged, onTextMode = setMode, onChange = updateSettings, onClose = dismiss)
                    else -> ReaderThemePanel(settings = settings, onChange = updateSettings,
                        wallpaperAvailable = wallpaperAvailable, useWallpaper = useWallpaper,
                        onWallpaper = { ui.useAppWallpaper = it; useWallpaper = it })
                }
            }
        }
        if (panel == ReaderPanel.INTERACTION) ReaderInteractionSheet(
            chapter = chapter, sourceName = sourceName,
            actions = effectiveItem.data.actions, detailHtml = effectiveItem.data.html,
            onDismiss = dismiss,
            onLaunchAction = { row ->
                dismiss()
                screenScope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            dev.yingzhou.app.reader.legado.account.ReadingAccountStore.put(
                                effectiveItem.sourceId, "__ui_dark",
                                InkReaderRules.night(settings.theme).toString())
                        }
                        dev.yingzhou.app.reader.legado.account.ReadingActions.launch(
                            effectiveItem.sourceId, row.script,
                            dev.yingzhou.app.reader.ReaderRichMarkup.actionContext(effectiveItem))
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) {
                        dev.yingzhou.app.reader.legado.account.ReadingActions.message(
                            "评论暂未打开，请重试或检查书源账号")
                    }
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
