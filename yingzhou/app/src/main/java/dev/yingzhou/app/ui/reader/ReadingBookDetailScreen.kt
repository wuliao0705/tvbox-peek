package dev.yingzhou.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import dev.yingzhou.app.ui.settings.SettingsSection
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.ui.selection.SelectionPanel
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.ReadingChapterIdentity
import dev.yingzhou.app.reader.ReaderProgressStore
import dev.yingzhou.app.reader.ReaderUiPreferences
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingBookDetailScreen(target: SourceSearchResult, sourceName: String, shelf: ReadingShelfStore,
    onBack: () -> Unit, onRead: (SourceSearchResult, Int, Int) -> Unit, autoRead: Boolean = false) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val progress = remember(context) { ReaderProgressStore(context) }
    val uiPreferences = remember(context) { ReaderUiPreferences(context) }
    val shelfState by shelf.state.collectAsState()
    var result by remember(target.key) { mutableStateOf<SourceSearchResult?>(null) }
    var error by remember(target.key) { mutableStateOf("") }
    var loading by remember(target.key) { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    var directory by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var reverse by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    val saved = shelfState.books.firstOrNull { it.origin.sourceId == target.origin.sourceId && it.vod.vodId == target.vod.vodId }
    val book = result?.vod ?: target.vod
    val groups = remember(book.vodPlayFrom, book.vodPlayUrl) { PlayUrlParser.parse(book.vodPlayFrom, book.vodPlayUrl) }
    val chapters = groups.flatMapIndexed { group, line -> line.episodes.mapIndexed { index, episode -> Triple(group, index, episode) } }
    val imageContent = remember(book, groups) { ReaderContentLabels.isImageContent(book, groups, target.origin.kind) }
    val mangaContent = remember(book, groups) { imageContent && ReaderContentLabels.isManga(book, groups) }
    val readingAt = ReadingChapterIdentity.find(target.origin.kind, book.vodId, saved?.chapterToken.orEmpty(),
        saved?.groupIndex ?: 0, chapters.map { Triple(it.first, it.second, it.third.url) })
    val open: (Int, Int) -> Unit = { group, chapter -> result?.let { current ->
        val previous = saved
        val episode = groups.getOrNull(group)?.episodes?.getOrNull(chapter)
        if (previous != null && episode != null && current.origin.kind == "LEGADO" &&
            ReadingChapterIdentity.same("LEGADO", current.vod.vodId, previous.chapterToken, episode.url)) {
            val old = PlaybackItem(previous.vod.vodName, previous.chapterName, PlayerData(), previous.origin.sourceId,
                previous.vod.vodId, previous.groupIndex, previous.chapterIndex, previous.chapterToken, 0L,
                previous.vod, emptyList(), previous.origin.extend, pythonPath = previous.origin.pythonPath, sourceKind = "LEGADO")
            val next = old.copy(vodId = current.vod.vodId, groupIndex = group, episodeIndex = chapter,
                episodeToken = episode.url, sourceExtend = current.origin.extend, pythonPath = current.origin.pythonPath)
            progress.migrateChapter(old, next)
            uiPreferences.migrateChapter(old, next)
        }
        onRead(current, group, chapter)
    } }
    var resumePrompt by remember { mutableStateOf("") }
    fun resume() {
        val token = saved?.chapterToken.orEmpty()
        val exact = readingAt
        if (exact != null) { open(exact.first, exact.second); return }
        if (token.isNotBlank()) {
            resumePrompt = "上次读的章节在目录更新后找不到了，请从目录选择；原阅读进度会暂留。"
            return
        }
        val first = chapters.firstOrNull { it.third.url.isNotBlank() }
        if (first != null) open(first.first, first.second) else message = "当前书籍没有可用章节，可刷新目录后重试。"
    }
    BackHandler { if (directory) directory = false else onBack() }
    LaunchedEffect(target.key, retry) {
        loading = true; error = ""
        var resolver: RecommendationResolver? = null
        try {
            val origin = target.origin.let { old -> if (old.kind == "PYTHON" && old.pythonPath.isBlank()) old.copy(
                pythonPath = AppGraph.content.subscriptions.pythonPath(old.site ?: error("书源信息缺失"))) else old }
            resolver = RecommendationResolver(origin)
            result = SourceSearchResult(resolver.detail(target.vod.vodId), origin)
            loading = false
            // The detail cover can still call this exact source's proxy while the page is visible.
            kotlinx.coroutines.awaitCancellation()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "书籍信息加载失败，请重试；已保存书架与阅读进度保留。" }
        finally { resolver?.close(); loading = false }
    }
    var autoOpened by remember(target.key) { mutableStateOf(false) }
    LaunchedEffect(result, autoRead, shelfState.loaded) {
        if (autoRead && result != null && shelfState.loaded && !autoOpened) { autoOpened = true; resume() }
    }
    Scaffold(containerColor = Color.Transparent, topBar = { TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent), title = { Text(if (directory) "章节目录" else "书籍信息") },
        navigationIcon = { IconButton(onClick = { if (directory) directory = false else onBack() }) { Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回") } },
        actions = { if (target.origin.kind == "LEGADO") TextButton(onClick = { account = true }) { Text("账号") }; TextButton(onClick = { retry++ }, enabled = !loading) { Text("刷新") } }) }, bottomBar = {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = {
                if (!busy) scope.launch {
                    busy = true
                    try { shelf.add(result ?: target, sourceName); message = "已加入书架" }
                    catch (e: Exception) { message = e.message ?: "保存书架失败" }
                    finally { busy = false }
                }
            }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !busy) { Text(if (saved != null) "已在书架" else "加入书架") }
            Button(onClick = { resume() }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !loading && result != null && chapters.isNotEmpty()) {
                Text(if ((saved?.lastReadAt ?: 0L) > 0) "继续阅读" else "开始阅读") }
        }
    }) { padding -> Column(Modifier.fillMaxSize().padding(padding)) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (error.isNotBlank()) Text(error, Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
        if (directory) {
            SelectionPanel(groups, readingAt?.first ?: 0, readingAt?.second ?: 0,
                onSelect = open, modifier = Modifier.weight(1f).fillMaxWidth(),
                title = ReaderContentLabels.directoryTitle(imageContent, mangaContent),
                unit = ReaderContentLabels.unit(imageContent, mangaContent),
                preferList = true, stateKey = target.key,
                declaredCount = dev.yingzhou.app.ui.selection.SelectionRules.declaredCount(book.vodRemarks))
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(Modifier.padding(horizontal = 4.dp, vertical = 12.dp)) {
                    ReadingCover(book.vodPic, book.vodName, Modifier.width(86.dp).height(118.dp))
                    Column(Modifier.weight(1f).padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(book.vodName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(sourceName.ifBlank { "原书源" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodyMedium)
                        val tags = (listOf(book.wordCount, book.typeName) + book.vodRemarks.split('·', '/', '，', ','))
                            .map { it.trim() }.filter { it.isNotBlank() }.distinct().take(6)
                        if (tags.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.fillMaxWidth()) {
                            tags.forEach { tag ->
                                Surface(shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f)) {
                                    Text(tag, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                        if (book.latest.isNotBlank()) Text(book.latest, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            }
            SettingsSection("内容简介") {
                Text(android.text.Html.fromHtml(book.vodContent, android.text.Html.FROM_HTML_MODE_LEGACY).toString().ifBlank { "暂无简介" },
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), style = MaterialTheme.typography.bodyLarge)
            }
            (result ?: target).let { ReadingBookActions(it) }
            SettingsSection("章节与进度") {
                TextButton(onClick = { directory = true }, enabled = chapters.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("查看目录 · ${chapters.size} 章", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    dev.yingzhou.app.ui.SvgIcon("chevron", null)
                }
                saved?.chapterName?.takeIf { it.isNotBlank() }?.let {
                    Text("上次读到：$it", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    } }
    if (account) ReadingLoginDialog(target.origin.sourceId, sourceName.ifBlank { "当前书源" }) { account = false }
    if (resumePrompt.isNotBlank()) {
        AlertDialog(onDismissRequest = { resumePrompt = "" }, title = { Text("续读位置已变化") }, text = { Text(resumePrompt) },
            confirmButton = { TextButton(onClick = { resumePrompt = ""; directory = true }) { Text("打开目录") } },
            dismissButton = { TextButton(onClick = { resumePrompt = "" }) { Text("稍后") } })
    }
    if (message.isNotBlank()) AlertDialog(onDismissRequest = { message = "" }, text = { Text(message) }, confirmButton = { TextButton(onClick = { message = "" }) { Text("确定") } })
}
