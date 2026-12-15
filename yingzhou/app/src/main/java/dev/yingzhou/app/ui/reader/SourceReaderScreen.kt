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
import kotlin.math.roundToInt

private enum class ReaderPanel { MENU, DIRECTORY, SEARCH, TYPE, THEME, TOUCH, JUMP }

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
    val screenScope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(ui.initialSettings(store)) }
    var textPaged by remember { mutableStateOf(ui.textPaged) }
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
    val updateSettings: (ReaderProgressStore.Settings) -> Unit = { value ->
        if (value.theme != settings.theme) {
            ui.daylight = if (InkReaderRules.night(value.theme)) settings.theme else value.theme
        }
        settings = value
        store.save(value)
    }
    val toggleTheme: () -> Unit = {
        updateSettings(settings.copy(theme = InkReaderRules.toggleTheme(settings.theme, ui.daylight)))
    }

    var pendingEntry by remember { mutableStateOf<ChapterEntry?>(null) }
    var entry by remember(item.identity) { mutableStateOf(pendingEntry?.takeIf { it.matches(item) }) }
    var retry by remember(item.identity) { mutableIntStateOf(0) }
    var effectiveItem by remember(item.identity) { mutableStateOf(item) }
    var document by remember(item.identity, retry) { mutableStateOf<ResolvedDocument?>(null) }
    var error by remember(item.identity, retry) { mutableStateOf<String?>(null) }
    var panel by remember(item.identity) { mutableStateOf<ReaderPanel?>(null) }
    var auto by remember(item.identity, retry) { mutableStateOf(false) }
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
        ReaderSpeechOwner(chapterKey = listenChapterKey, text = listenText)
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
            effectiveItem = if (retry > 0) repo.refresh(item) else item
            val loaded = repo.load(effectiveItem)
            // Do not erase a saved position for an unresolved selection or a failed load.
            if (entry?.atEnd == false) {
                if (loaded is ResolvedDocument.Text) { ui.saveTextOffset(item, 0); ui.saveRichOffset(item, 0) }
                store.save(item, ReaderProgressStore.Position())
            }
            document = loaded
            if (loaded is ResolvedDocument.Text) {
                try {
                    ReadingShelfStore.get(context).recordReading(effectiveItem, if (item.sourceKind == "LEGADO") item.sourceExtend.substringAfter('|', "") else "")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { AppLog.record("阅读", "书架进度保存失败", "ERROR", detail = e.javaClass.simpleName) }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: ReaderException) { error = e.message ?: "内容加载失败，请重试" }
        catch (_: Exception) { error = "阅读内容暂时不可用，请重试" }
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
            Box(Modifier.fillMaxSize().inkPaper(!images && settings.theme in setOf(3, 6)).statusBarsPadding().navigationBarsPadding()) {
                Column(Modifier.fillMaxSize()) {
                    if (!images) Row(Modifier.fillMaxWidth().height(42.dp).padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(chapter, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                            color = palette.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.sourceKind == "LEGADO") IconButton(onClick = { showLogin = true }) {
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
                                    Spacer(Modifier.height(12.dp))
                                    Button(onClick = reload) { Text(if (images) "重试本话" else "重试本章") }
                                    TextButton(onClick = { directory(false) }) { Text("打开目录") }
                                }
                            }
                            is ResolvedDocument.Text -> key(item.identity) {
                                val rich = effectiveItem.sourceKind == "LEGADO" && effectiveItem.data.html.isNotBlank() &&
                                    (effectiveItem.data.actions.isNotBlank() && effectiveItem.data.actions != "[]" ||
                                        effectiveItem.data.html.contains("<img", ignoreCase = true) || effectiveItem.data.html.contains("@onclick:"))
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
                            loading = loading, directory = { directory(false) }, modifier = Modifier)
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
                                    auto = { setMode(false); dismiss(); auto = true },
                                    type = type, config = { auto = false; panel = ReaderPanel.THEME },
                                    touch = { auto = false; panel = ReaderPanel.TOUCH },
                                    switchMode = { setMode(!textPaged); dismiss() }, star = onFavorite,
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
                        textPaged = textPaged, onTextMode = setMode, onChange = updateSettings)
                    else -> ReaderThemePanel(settings = settings, onChange = updateSettings,
                        wallpaperAvailable = wallpaperAvailable, useWallpaper = useWallpaper,
                        onWallpaper = { ui.useAppWallpaper = it; useWallpaper = it })
                }
            }
        }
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
