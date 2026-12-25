package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import dev.yingzhou.app.ui.settings.SettingsSection
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.ui.selection.SelectionPanel
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.DetailMoreMenuRules
import dev.yingzhou.app.reader.ReaderChapterCache
import dev.yingzhou.app.reader.ReadingResumeRules
import dev.yingzhou.app.reader.ShelfPresence
import dev.yingzhou.app.reader.TrialReadRules
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.SourceCapability
import dev.yingzhou.app.reader.legado.SourceDetailSignals
import dev.yingzhou.app.reader.ReaderProgressStore
import dev.yingzhou.app.reader.ReaderTocCache
import dev.yingzhou.app.reader.DetailLoadState
import dev.yingzhou.app.reader.DetailTocStateRules
import dev.yingzhou.app.reader.legado.BookRules
import dev.yingzhou.app.subscription.TvBoxJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import dev.yingzhou.app.reader.ReaderUiPreferences
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.reader.bookshelf.ReadingShelfStore
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.isActive
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingBookDetailScreen(initialTarget: SourceSearchResult, initialSourceName: String, shelf: ReadingShelfStore,
    onBack: () -> Unit, onRead: (SourceSearchResult, Int, Int) -> Unit, autoRead: Boolean = false,
    onResumeConsumed: () -> Unit = {},
    onChangedSource: (SourceSearchResult, String) -> Unit = { _, _ -> }) {
    // 换源后先本地切到新书详情（工作区同时回写，返回列表再进也是新源）。
    var changedSource by remember(initialTarget.key) {
        mutableStateOf<Pair<SourceSearchResult, String>?>(null) }
    val target = changedSource?.first ?: initialTarget
    val sourceName = changedSource?.second ?: initialSourceName
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val progress = remember(context) { ReaderProgressStore(context) }
    val uiPreferences = remember(context) { ReaderUiPreferences(context) }
    val shelfState by shelf.state.collectAsState()
    var result by remember(target.key) { mutableStateOf<SourceSearchResult?>(null) }
    var error by remember(target.key) { mutableStateOf("") }
    var loading by remember(target.key) { mutableStateOf(true) }
    var retry by remember(target.key) { mutableIntStateOf(0) }
    val renderedRequest = retry
    fun refresh() {
        if (!loading) {
            loading = true
            retry++
        }
    }
    // 登录态保存续跑：网页登录保存/书源 refreshBookInfo 等发 contentRefresh，
    // 详情+目录按新登录态重拉，不停在游客目录（此前只有阅读器章节监听，
    // 从详情登录后目录不更新，用户以为登录没生效）。加载中收到先挂起，
    // 本轮结束再补刷一次，不被 refresh() 的 loading 门控吞掉。
    val contentRefresh by dev.yingzhou.app.reader.legado.account.ReadingActions.contentRefresh.collectAsState()
    var handledContentRefresh by remember(target.key) {
        mutableLongStateOf(dev.yingzhou.app.reader.legado.account.ReadingActions.contentRefresh.value)
    }
    var lastAutoRefreshAt by remember(target.key) { mutableLongStateOf(0L) }
    LaunchedEffect(contentRefresh, loading, target.key) {
        if (target.origin.kind == "LEGADO" && contentRefresh > handledContentRefresh &&
            dev.yingzhou.app.reader.legado.account.ReadingActions.contentRefreshSource == target.origin.sourceId &&
            !loading) {
            handledContentRefresh = contentRefresh
            // 源在详情脚本里自发 refreshBookInfo 会形成刷新环；用户登录
            // 驱动的刷新间隔远大于此，10 秒内重复信号直接丢弃。
            val now = System.currentTimeMillis()
            if (now - lastAutoRefreshAt > 10_000) {
                lastAutoRefreshAt = now
                refresh()
            }
        }
    }
    var directory by remember(target.key) { mutableStateOf(false) }
    // 详情/目录双状态机：目录独立加载/失败/重试，不连坐详情。
    var tocError by remember(target.key) { mutableStateOf("") }
    var tocLoading by remember(target.key) { mutableStateOf(false) }
    var hasCachedToc by remember(target.key) { mutableStateOf(false) }
    val tocCache = remember(context) { ReaderTocCache(context) }
    
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(false) }
    val saved = shelfState.books.firstOrNull { it.origin.sourceId == target.origin.sourceId && it.vod.vodId == target.vod.vodId }
    // 编辑信息落盘在书架记录上；详情数据来自源，本地覆盖让改动立刻可见。
    var editedInfo by remember(target.key) { mutableStateOf<Triple<String, String, String>?>(null) }
    val baseBook = result?.vod ?: target.vod
    val book = editedInfo?.let { baseBook.copy(vodName = it.first, author = it.second, vodContent = it.third) }
        ?: baseBook
    // 试读语义以查书架为准：未加载完不下结论，已在架才不是试读。
    val presence = TrialReadRules.presence(shelfState.loaded, saved != null)
    val groups = remember(book.vodPlayFrom, book.vodPlayUrl) { PlayUrlParser.parse(book.vodPlayFrom, book.vodPlayUrl) }
    val chapters = remember(groups) { groups.flatMapIndexed { group, line ->
        line.episodes.mapIndexed { index, episode -> Triple(group, index, episode) }.filter { it.third.url.isNotBlank() }
    } }
    val format = remember(book, groups) { readingFormat(book, groups) }
    // 按源能力决定分区显隐：Legado 源读定义 JSON 解析能力集；非 Legado 源无定义，
    // 只认详情 actions/detailHtml 信号（与旧行为一致）。定义读取失败不隐藏已知入口。
    var sourceDefinition by remember(target.key) { mutableStateOf<String?>(null) }
    var definitionChecked by remember(target.key) { mutableStateOf(false) }
    LaunchedEffect(target.key) {
        if (target.origin.kind == "LEGADO") {
            sourceDefinition = runCatching { LegadoStore.read(target.origin.sourceId) }.getOrNull()
        }
        definitionChecked = true
    }
    val capabilities = remember(sourceDefinition, book.actions, book.detailHtml) {
        SourceCapability.parse(sourceDefinition, SourceDetailSignals(book.actions, book.detailHtml))
    }
    val currentRequest by rememberUpdatedState(retry)
    val readingAt = remember(target.key, saved?.chapterToken, saved?.groupIndex, chapters) {
        ReadingResumeRules.locate(target.origin.kind, book.vodId, saved?.chapterToken.orEmpty(),
            saved?.groupIndex ?: 0, chapters.map { Triple(it.first, it.second, it.third.url) })
    }
    // 点章不被 loading 吞：目录已显示（缓存/列表）就能进正文，刷新在后台继续。
    val open: (Int, Int) -> Unit = { group, chapter -> (result ?: target).let { current ->
        val previous = saved
        val episode = groups.getOrNull(group)?.episodes?.getOrNull(chapter)
        if (previous != null && episode != null && current.origin.kind in setOf("LEGADO", "PYTHON")) {
            val prior = PlaybackItem(previous.vod.vodName, previous.chapterName, PlayerData(), previous.origin.sourceId,
                previous.vod.vodId, previous.groupIndex, previous.chapterIndex, previous.chapterToken, 0L,
                previous.vod, PlayUrlParser.parse(previous.vod.vodPlayFrom, previous.vod.vodPlayUrl), previous.origin.extend,
                pythonPath = previous.origin.pythonPath, sourceKind = previous.origin.kind)
            val selected = prior.copy(vod = current.vod, groups = groups, groupIndex = group, episodeIndex = chapter,
                episodeToken = episode.url, sourceExtend = current.origin.extend, pythonPath = current.origin.pythonPath,
                sourceKind = current.origin.kind)
            ReadingResumeRules.migration(prior, selected)?.let { plan ->
                progress.migrateChapter(plan)
                uiPreferences.migrateChapter(plan)
            }
        }
        onRead(current, group, chapter)
    } }
    var resumePrompt by remember { mutableStateOf("") }
    var removingShelf by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var clearingCache by remember { mutableStateOf(false) }
    var editingInfo by remember { mutableStateOf(false) }
    var movingGroup by remember { mutableStateOf(false) }
    var changingSource by remember(target.key) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val moreState = DetailMoreMenuRules.menu(
        bookId = book.vodId,
        tocIsDetailPage = capabilities.tocIsDetailPage,
        tocDeclared = dev.yingzhou.app.reader.legado.SourceDetailField.TOC_URL in capabilities.detailFields,
        onShelf = saved != null,
        chapterCount = chapters.size,
    )
    fun resume() {
        val exact = readingAt
        if (exact != null) { open(exact.first, exact.second); return }
        if (ReadingResumeRules.hasHistory(saved?.lastReadAt ?: 0L, saved?.chapterName.orEmpty(), saved?.chapterToken.orEmpty())) {
            resumePrompt = "上次阅读的章节无法可靠定位，请从目录手动选择；原进度会保留，不会跳到首章。"
            return
        }
        val first = chapters.firstOrNull { it.third.url.isNotBlank() }
        if (first != null) open(first.first, first.second) else message = "当前书籍没有可用章节，可刷新目录后重试。"
    }
    // 目录为空时 directory 标志不生效：此前续读提示点「打开目录」而目录
    // 为空，会出现详情页没底栏、标题不对、按一次返回无反应的假死状态。
    val showDirectory = directory && chapters.isNotEmpty()
    LaunchedEffect(directory, chapters.isEmpty(), loading, tocLoading) {
        if (directory && chapters.isEmpty() && !loading && !tocLoading) directory = false
    }
    BackHandler { if (showDirectory) directory = false else onBack() }
    LaunchedEffect(target.key, retry) {
        loading = true; error = ""; tocError = ""; hasCachedToc = false
        val generation = retry
        var resolver: RecommendationResolver? = null
        try {
            val origin = target.origin.let { old -> if (old.kind == "PYTHON" && old.pythonPath.isBlank()) old.copy(
                pythonPath = AppGraph.content.subscriptions.pythonPath(old.site ?: error("书源信息缺失"))) else old }
            // TOC 落盘先显：断网/重启也能看目录、定位已缓存章。
            val cached = withContext(Dispatchers.IO) {
                tocCache.read(origin.sourceId, target.vod.vodId) }
            if (cached != null && DetailTocStateRules.accept(generation, retry)) {
                hasCachedToc = true
                if (result == null) result = SourceSearchResult(
                    target.vod.copy(vodPlayFrom = cached.playFrom, vodPlayUrl = cached.playUrl), origin)
            }
            if (origin.kind == dev.yingzhou.app.reader.local.LocalBookStore.KIND) {
                // 本地书：目录来自导入索引，不走网络/resolver。
                val localBook = withContext(Dispatchers.IO) {
                    dev.yingzhou.app.reader.local.LocalBookStore.find(
                        context, dev.yingzhou.app.reader.local.LocalBookStore.bookIdOf(origin.sourceId))
                } ?: error("本地书文件已移除，请在书架重新导入")
                if (DetailTocStateRules.accept(generation, retry)) {
                    result = SourceSearchResult(
                        dev.yingzhou.app.reader.local.LocalBookStore.vod(localBook)
                            .withListing(target.vod), origin)
                    hasCachedToc = true
                }
                loading = false
                kotlinx.coroutines.awaitCancellation()
            } else if (origin.kind == "LEGADO") {
                // 单次 detail（详情+目录一次跑完）：旧版 detailInfo 后再 toc，
                // 同一详情页抓两遍、jsLib/loginCheck 初始化两遍，还串行占同源锁，
                // 番茄这类重源体感就是详情转圈半天。失败才降级只取详情，
                // 目录错误留在目录区重试，不连坐详情。
                tocLoading = true
                try {
                    val full = withTimeout(60_000) {
                        TvBoxJson.list(BookRules.call(origin.sourceId, "detail", target.vod.vodId))
                            .firstOrNull() } ?: error("该推荐条目暂无可播放详情")
                    currentCoroutineContext().ensureActive()
                    if (DetailTocStateRules.accept(generation, retry)) {
                        result = SourceSearchResult(full.withListing(target.vod), origin)
                        tocError = ""
                        if (full.vodPlayUrl.isNotBlank()) {
                            withContext(Dispatchers.IO) {
                                tocCache.write(origin.sourceId, target.vod.vodId,
                                    full.vodPlayFrom, full.vodPlayUrl) }
                            hasCachedToc = true
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (!DetailTocStateRules.accept(generation, retry)) return@LaunchedEffect
                    val detailFailure = e
                    try {
                        val info = withTimeout(45_000) {
                            TvBoxJson.list(BookRules.call(origin.sourceId, "detailInfo", target.vod.vodId))
                                .firstOrNull() } ?: throw detailFailure
                        currentCoroutineContext().ensureActive()
                        if (DetailTocStateRules.accept(generation, retry)) {
                            val merged = info.withListing(target.vod).let { vod ->
                                if (vod.vodPlayUrl.isBlank() && cached != null)
                                    vod.copy(vodPlayFrom = cached.playFrom, vodPlayUrl = cached.playUrl) else vod }
                            result = SourceSearchResult(merged, origin)
                            tocError = readingDetailMessage(detailFailure)
                        }
                    } catch (e2: CancellationException) { throw e2 }
                    catch (e2: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (result == null) error = readingDetailMessage(e2)
                        else tocError = readingDetailMessage(e2)
                    }
                } finally { tocLoading = false }
                loading = false
            } else {
                resolver = RecommendationResolver(origin)
                // 与 Legado 分支同界：Python/HTTP 源卡死不能让详情无限转圈、
                // 刷新钮永久禁用；超时走下方统一提示，已有目录保留。
                val detail = withTimeout(60_000) { resolver.detail(target.vod.vodId) }
                currentCoroutineContext().ensureActive()
                if (DetailTocStateRules.accept(generation, retry)) {
                    result = SourceSearchResult(detail.withListing(target.vod), origin)
                    if (detail.vodPlayUrl.isNotBlank()) withContext(Dispatchers.IO) {
                        tocCache.write(origin.sourceId, target.vod.vodId,
                            detail.vodPlayFrom, detail.vodPlayUrl) }
                }
                if (detail.vodPlayUrl.isBlank()) directory = false
                loading = false
                kotlinx.coroutines.awaitCancellation()
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (result == null) error = "书籍信息加载超时，请重试。"
            else tocError = "目录加载超时，可在目录区重试。"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (result == null) error = readingDetailMessage(e)
            else tocError = readingDetailMessage(e)
        } finally {
            if (currentCoroutineContext().isActive) { loading = false; tocLoading = false }
            resolver?.close()
        }
    }
    LaunchedEffect(result, autoRead, shelfState.loaded, loading, error, chapters, tocError) {
        if (autoRead && !loading && shelfState.loaded) {
            when {
                // 目录还没拿到（游客态失败/为空）：保留续读意图，用户登录或
                // 刷新后目录一到就自动进章，不在失败那一刻把意图吞掉。
                chapters.isEmpty() && saved?.chapterToken?.isNotBlank() == true -> Unit
                else -> {
                    onResumeConsumed()
                    if (error.isEmpty() && result != null && chapters.isNotEmpty() &&
                        saved?.chapterToken?.isNotBlank() == true) resume()
                }
            }
        }
    }
    val surface = pageAppearanceColor(true, MaterialTheme.colorScheme.surface)
    val stackButtons = LocalDensity.current.fontScale >= 1.5f && LocalConfiguration.current.screenWidthDp < 420
    val readLabel = (if ((saved?.lastReadAt ?: 0L) > 0) "继续" else "开始") + format.verb
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = surface), title = {
            Text(if (showDirectory) format.directory else "作品详情", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }, navigationIcon = {
            IconButton(onClick = { if (showDirectory) directory = false else onBack() }) {
                Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回")
            }
        }, actions = {
            // 登录入口按源能力显示：定义明确无登录才隐藏，未读到定义时保留。
            if (target.origin.kind == "LEGADO" &&
                (!definitionChecked || sourceDefinition == null || capabilities.login)) IconButton(onClick = { account = true }) {
                Icon(dev.yingzhou.app.ui.appGlyph("user"), "当前书源账号")
            }
            IconButton(onClick = { refresh() }, enabled = !loading) {
                Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新详情和目录")
            }
            Box {
                IconButton(onClick = { moreMenu = true }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("more"), "更多详情操作")
                }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(if (moreState.bookUrl != null) "复制书URL" else "复制书URL（无公开地址）") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("copy"), null) },
                        enabled = moreState.bookUrl != null,
                        onClick = {
                            moreMenu = false
                            moreState.bookUrl?.let {
                                clipboard.setText(AnnotatedString(it)); message = "已复制书URL"
                            }
                        })
                    if (moreState.tocUrlKind != DetailMoreMenuRules.TocUrl.NOT_APPLICABLE) {
                        DropdownMenuItem(
                            text = { Text(if (moreState.tocUrl != null) "复制目录URL" else "复制目录URL（源未提供地址）") },
                            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("copy"), null) },
                            enabled = moreState.tocUrl != null,
                            onClick = {
                                moreMenu = false
                                moreState.tocUrl?.let {
                                    clipboard.setText(AnnotatedString(it)); message = "已复制目录URL"
                                }
                            })
                    }
                    DropdownMenuItem(
                        text = { Text("换源") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("switch"), null) },
                        enabled = result != null && !busy && shelfState.loaded,
                        onClick = { moreMenu = false; changingSource = true })
                    DropdownMenuItem(
                        text = { Text("清除本书缓存") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null) },
                        enabled = moreState.canClearCache && !busy,
                        onClick = { moreMenu = false; clearingCache = true })
                    DropdownMenuItem(
                        text = { Text(if (moreState.canEditInfo) "编辑信息" else "编辑信息（加入书架后）") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("edit"), null) },
                        enabled = moreState.canEditInfo && !busy,
                        onClick = { moreMenu = false; editingInfo = true })
                    DropdownMenuItem(
                        text = { Text(if (moreState.canChangeGroup)
                            "改分组 · ${saved?.group.orEmpty()}" else "改分组（加入书架后）") },
                        leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("folder"), null) },
                        enabled = moreState.canChangeGroup && !busy,
                        onClick = { moreMenu = false; movingGroup = true })
                }
            }
        })
    }, bottomBar = {
        if (!showDirectory) Surface(color = surface, tonalElevation = 1.dp) {
            val shelfAction: @Composable (Modifier) -> Unit = { size ->
                OutlinedButton(onClick = {
                    if (saved != null) removingShelf = true
                    // 试读转正只走这个明确加入动作（canPromote 门控书架已加载）。
                    else if (TrialReadRules.canPromote(shelfState.loaded, saved != null, busy)) scope.launch {
                        busy = true
                        try { shelf.add(result ?: target, sourceName); message = "已加入书架" }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { message = "保存书架失败，请重试" }
                        finally { busy = false }
                    }
                }, size.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp), enabled = !busy && shelfState.loaded) {
                    Text(if (saved != null) "已在书架 · 移出" else if (busy) "正在保存" else "加入书架")
                }
            }
            val readAction: @Composable (Modifier) -> Unit = { size ->
                Button(onClick = { resume() }, size.heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp),
                    enabled = chapters.isNotEmpty() && shelfState.loaded) { Text(readLabel) }
            }
            val bar = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)
            if (stackButtons) Column(bar, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                readAction(Modifier.fillMaxWidth()); shelfAction(Modifier.fillMaxWidth())
            } else Row(bar, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // 主行动（开始/继续阅读）更宽靠右拇指区，加入书架次级靠左。
                val (shelfWeight, readWeight) = ReaderZoneUpgrade.detailActionWeights(false)
                shelfAction(Modifier.weight(shelfWeight))
                readAction(Modifier.weight(readWeight))
            }
        }
    }) { padding -> Column(Modifier.fillMaxSize().padding(padding)) {
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (showDirectory) {
            if (error.isNotEmpty()) ReadingRetryNotice(error, loading) { refresh() }
            val request = renderedRequest
            SelectionPanel(groups, readingAt?.first ?: 0, readingAt?.second ?: 0,
                onSelect = { group, chapter ->
                    if (ReadingResumeRules.canSelect(loading, request, currentRequest)) open(group, chapter)
                }, modifier = Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth()
                    .align(Alignment.CenterHorizontally).navigationBarsPadding(),
                title = format.directory, unit = format.unit, preferList = true, stateKey = target.key,
                declaredCount = dev.yingzhou.app.ui.selection.SelectionRules.declaredCount(book.vodRemarks))
        } else Column(Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth()
            .align(Alignment.CenterHorizontally).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            ReadingDetailHero(book, sourceName, format, capabilities)
            if (presence == ShelfPresence.NOT_SHELF && result != null) {
                Text("试读中 · 未加入书架，阅读不会自动入架；点「加入书架」才保存到书架",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (error.isNotBlank()) ReadingRetryNotice(error, loading) { refresh() }
            SettingsSection("目录与进度") {
                // 目录状态只认 DetailTocStateRules 一份判定：加载中（含非
                // Legado/本地分支 tocLoading 未置位时）不闪「暂无可用内容」，
                // 目录失败独立重试、不连坐详情。
                val tocState = DetailTocStateRules.tocState(
                    loading = tocLoading || loading, chapterCount = chapters.size,
                    error = tocError, hasCachedToc = hasCachedToc && chapters.isNotEmpty())
                when (tocState) {
                    DetailLoadState.READY -> TextButton(onClick = { directory = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("${format.directory} · ${chapters.size} ${format.unit}", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge)
                        dev.yingzhou.app.ui.SvgIcon("chevron", null)
                    }
                    DetailLoadState.LOADING, DetailLoadState.NOT_LOADED ->
                        Text("正在获取目录…", Modifier.padding(16.dp))
                    DetailLoadState.ERROR -> Column(Modifier.padding(16.dp)) {
                        Text("目录加载失败，详情不受影响", style = MaterialTheme.typography.bodyMedium)
                        Text(tocError, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { refresh() }, enabled = !loading && !tocLoading) {
                            Text("重试目录") }
                    }
                    DetailLoadState.EMPTY ->
                        if (error.isEmpty()) ReaderEmptyState("暂无可用章节",
                            "书源没有返回目录，可刷新重试；书架与进度不受影响。",
                            actionLabel = if (loading) "" else "刷新目录",
                            onAction = { refresh() })
                        else ReaderEmptyState("目录暂时不可用", "已保留书架和阅读进度，稍后刷新即可。")
                }
                if (tocError.isNotBlank() && chapters.isNotEmpty()) Text(
                    "目录刷新失败，正在显示已保存目录；点右上角刷新可重试",
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                saved?.chapterName?.takeIf { it.isNotBlank() }?.let {
                    Text("上次位置 · $it", Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (capabilities.download) {
                    Text("下载源 · 文件阅读尚未适配，可换源阅读",
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { changingSource = true },
                    enabled = result != null && !busy && shelfState.loaded,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("switch"), null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (saved != null) "换源 · 进度与书架一起迁移" else "换源阅读",
                        Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    dev.yingzhou.app.ui.SvgIcon("chevron", null)
                }
            }
            val intro = remember(book.vodContent) { readingPlainText(book.vodContent) }
            // Rich intro actions (番茄: "💬 书籍讨论 评论与回复 ›@onclick:…") are the
            // BOOK discussion entry: hide the raw script, render a tappable row
            // right under the intro text (emoji facts stay in the intro).
            // 讨论入口与书评区同一门控：源不支持书评（或条目是视频）时不显示，
            // 不让聚合源的视频条目套上书籍讨论。
            val discussionRows = remember(book.actions, book.detailHtml, capabilities.bookReview, format.label) {
                if (!capabilities.bookReview || format.label == "视频") emptyList()
                else readingBookActions(book.actions, book.detailHtml).filter { it.isBookDiscussion() }
            }
            val launchDiscussion = rememberBookActionLauncher(result ?: target)
            val showIntroText = intro.isNotEmpty() && readingIntroVisible(book, capabilities, false)
            if (showIntroText || discussionRows.isNotEmpty()) SettingsSection("内容简介") {
                var expanded by remember(intro) { mutableStateOf(false) }
                var overflow by remember(intro) { mutableStateOf(false) }
                if (showIntroText) Text(intro, Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow }, style = MaterialTheme.typography.bodyMedium)
                if (showIntroText && (overflow || expanded)) TextButton({ expanded = !expanded }, Modifier.heightIn(min = 48.dp)) {
                    Text(if (expanded) "收起简介" else "展开简介")
                }
                discussionRows.forEach { row ->
                    TextButton(onClick = { launchDiscussion(row) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("danmaku"), null, Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(row.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        dev.yingzhou.app.ui.SvgIcon("chevron", null)
                    }
                }
            }
            // 评论区按源能力显示：任一层级（书评/章评/段评）有明确信号才出现，
            // 有什么显示什么；全不支持整块隐藏；视频条目（聚合源）不套评论。
            if (capabilities.anyReview && format.label != "视频" && !capabilities.download) {
                SettingsSection(if (capabilities.bookReview) "书评与讨论" else "阅读互动") {
                    ReadingReviewSection(book.vodScore, book.vodDoubanScore, capabilities,
                        hasDiscussionEntry = discussionRows.isNotEmpty())
                }
            }
            // 源自定义按钮（customButton）：Archive 按能力显示，点按才执行源脚本；
            // 此前只被能力判定读取、从不渲染，书评按钮指向不存在的入口。
            val customButtons = remember(sourceDefinition, capabilities, format.label, discussionRows) {
                dev.yingzhou.app.reader.legado.SourceCapability.customButtons(sourceDefinition)
                    .filter { (name, _) -> customButtonVisible(name,
                        capabilities.bookReview, capabilities.chapterReview,
                        capabilities.paragraphReview,
                        isVideoOrDownload = format.label == "视频" || capabilities.download,
                        hasDiscussionEntry = discussionRows.isNotEmpty()) }
            }
            if (customButtons.isNotEmpty() && target.origin.kind == "LEGADO") {
                val launchCustom = rememberBookActionLauncher(result ?: target)
                SettingsSection("书源按钮") {
                    customButtons.forEach { (name, click) ->
                        TextButton(onClick = { launchCustom(BookAction(name, click)) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            dev.yingzhou.app.ui.SvgIcon("chevron", null)
                        }
                    }
                }
            }
            ReadingBookActions(result ?: target,
                excludeScripts = discussionRows.map { it.script }.toSet(),
                capabilities = capabilities, isVideo = format.label == "视频")
        }
    } }
    if (changingSource && result != null) {
        val currentResult = result!!
        ChangeSourceSheet(current = currentResult, bookName = book.vodName, author = book.author,
            onDismiss = { changingSource = false }) { option ->
            try {
                val outcome = executeChangeSource(context, shelf,
                    ChangeSourceOld(currentResult, sourceName, saved, groups,
                        saved?.groupIndex ?: 0, saved?.chapterIndex ?: 0,
                        saved?.chapterName.orEmpty(), saved?.lastReadAt ?: 0L),
                    option, resolveChapter = false)
                changedSource = outcome.result to outcome.sourceName
                onChangedSource(outcome.result, outcome.sourceName)
                message = when {
                    saved == null -> "已换到「${outcome.sourceName}」"
                    outcome.oldRemoved -> "已换源到「${outcome.sourceName}」，进度与书架已迁移" +
                        if (outcome.cacheRemapped > 0) "，${outcome.cacheRemapped} 章缓存已跟随" else ""
                    else -> "已换源到「${outcome.sourceName}」，新旧两本都在书架，可手动移出旧的"
                }
                null
            } catch (e: CancellationException) { throw e }
            catch (e: ChangeSourceException) { e.message }
            catch (_: Exception) { "换源失败，原书已保留，可重试" }
        }
    }
    if (account) ReadingLoginDialog(target.origin.sourceId, sourceName.ifBlank { "当前书源" }) { account = false }
    if (resumePrompt.isNotBlank()) {
        AlertDialog(onDismissRequest = { resumePrompt = "" }, title = { Text("续读位置已变化") }, text = { Text(resumePrompt) },
            confirmButton = { TextButton(onClick = {
                resumePrompt = ""
                if (chapters.isNotEmpty()) directory = true
                else { message = "目录尚未加载，正在重新获取"; refresh() }
            }) { Text(if (chapters.isNotEmpty()) "打开目录" else "刷新目录") } },
            dismissButton = { TextButton(onClick = { resumePrompt = "" }) { Text("稍后") } })
    }
    if (removingShelf) AlertDialog(onDismissRequest = { removingShelf = false },
        title = { Text("移出书架？") },
        text = { Text("将把「${book.vodName}」从书架移除，阅读进度保留，下次加入可继续。") },
        confirmButton = { TextButton(onClick = {
            removingShelf = false
            val key = saved?.key
            if (key != null && !busy) scope.launch {
                busy = true
                try { shelf.remove(setOf(key)); message = "已移出书架" }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "移出书架失败，请重试" }
                finally { busy = false }
            }
        }) { Text("移出", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { removingShelf = false }) { Text("取消") } })
    if (clearingCache) AlertDialog(onDismissRequest = { clearingCache = false },
        title = { Text("清除本书缓存？") },
        text = { Text("只清除「${book.vodName}」已缓存的章节内容，不影响书架、进度和其他书籍；下次阅读重新加载。") },
        confirmButton = { TextButton(onClick = {
            clearingCache = false
            if (!busy) scope.launch {
                busy = true
                try {
                    val removed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        ReaderChapterCache(context).clearBook(
                            target.origin.sourceId, book.vodId, chapters.map { it.third.url })
                    }
                    message = if (removed > 0) "已清除本书缓存（$removed 章）" else "本书暂无章节缓存"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "清除缓存失败，请重试" }
                finally { busy = false }
            }
        }) { Text("清除", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { clearingCache = false }) { Text("取消") } })
    if (editingInfo && saved != null) {
        var editName by remember(saved.key, book.vodName) { mutableStateOf(book.vodName) }
        var editAuthor by remember(saved.key, book.author) { mutableStateOf(book.author) }
        var editIntro by remember(saved.key) {
            mutableStateOf(editedInfo?.third ?: readingPlainText(book.vodContent)) }
        AlertDialog(onDismissRequest = { editingInfo = false },
            title = { Text("编辑信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(editName, { editName = it.take(120) },
                        label = { Text("书名") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                    OutlinedTextField(editAuthor, { editAuthor = it.take(80) },
                        label = { Text("作者") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                    OutlinedTextField(editIntro, { editIntro = it.take(4000) },
                        label = { Text("简介") }, minLines = 3, maxLines = 6,
                        modifier = Modifier.fillMaxWidth(), colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                }
            },
            confirmButton = { TextButton(
                enabled = editName.isNotBlank() && !busy,
                onClick = {
                    val key = saved.key
                    editingInfo = false
                    scope.launch {
                        busy = true
                        try {
                            shelf.updateInfo(key, editName, editAuthor, editIntro)
                            editedInfo = DetailMoreMenuRules.editedInfo(editName, editAuthor, editIntro)
                            message = "已保存书籍信息"
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { message = "保存书籍信息失败，请重试" }
                        finally { busy = false }
                    }
                }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { editingInfo = false }) { Text("取消") } })
    }
    if (movingGroup && saved != null) AlertDialog(onDismissRequest = { movingGroup = false },
        title = { Text("改分组") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (shelfState.groups.isEmpty())
                    ReaderEmptyState("还没有分组", "先在书架分组管理里新建分组。")
                shelfState.groups.forEach { group ->
                    ReaderChoiceRow(group, selected = group == saved.group,
                        subtitle = if (group == saved.group) "当前分组" else "",
                        enabled = !busy,
                        onClick = {
                            movingGroup = false
                            if (group != saved.group && !busy) scope.launch {
                                busy = true
                                try { shelf.move(setOf(saved.key), group); message = "已移到「$group」" }
                                catch (e: CancellationException) { throw e }
                                catch (_: Exception) { message = "改分组失败，请重试" }
                                finally { busy = false }
                            }
                        })
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { movingGroup = false }) { Text("取消") } })
    if (message.isNotBlank()) AlertDialog(onDismissRequest = { message = "" }, text = { Text(message) }, confirmButton = { TextButton(onClick = { message = "" }) { Text("确定") } })
}

@Composable
private fun ReadingRetryNotice(message: String, loading: Boolean, retry: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer.copy(alpha = .78f), shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = retry, enabled = !loading, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
        }
    }
}

@Composable
private fun ReadingDetailHero(book: Vod, sourceName: String, format: ReadingFormat,
    capabilities: dev.yingzhou.app.reader.legado.SourceCapabilities) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.5f
        // 只显示源能力字段（无定义时按非空）；合成 remarks 不再重复分类/字数。
        val facts = readingDetailFacts(book, capabilities)
        val cover: @Composable () -> Unit = {
            ReadingCover(book.vodPic, book.vodName, Modifier.width(88.dp).height(118.dp), book.vodPicHeaders)
        }
        val details: @Composable ColumnScope.() -> Unit = {
            Text(book.vodName.ifBlank { "未命名作品" },
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = ReaderHierarchy.DETAIL_TITLE_SP.sp,
                    lineHeight = ReaderHierarchy.DETAIL_TITLE_LINE_SP.sp),
                fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(listOf(sourceName.ifBlank { "原书源" }, format.label).filter { it.isNotBlank() }
                .distinct().joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // 事实行芯片化：作者/字数/状态等横滑一排，不再逐行堆高详情头。
            if (facts.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                facts.forEach { fact ->
                    Surface(shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = androidx.compose.foundation.BorderStroke(1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))) {
                        Text(fact, Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // 标签胶囊只取 remarks 新增段（分类/字数已在事实行），源未声明
            // kind 时不拿 remarks 猜分类标签。
            val tags = if (!capabilities.parseOk ||
                dev.yingzhou.app.reader.legado.SourceDetailField.KIND in capabilities.detailFields)
                extraRemarkParts(book).take(4) else emptyList()
            if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                tags.forEach { tag ->
                    Surface(shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(tag, Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        // 详情头：封面放大模糊作底 + 渐变融进页面，封面/书名压其上（映舟自己的层级）。
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))) {
            if (book.vodPic.isNotBlank()) {
                val coverContext = LocalContext.current
                val backdropModel = remember(coverContext, book.vodPic, book.vodPicHeaders) {
                    dev.yingzhou.app.ui.imaging.CoverUrl.request(
                        coverContext, book.vodPic, book.vodPicHeaders, 0,
                        targetPx = 160, onError = {})
                }
                coil.compose.AsyncImage(
                    model = backdropModel, contentDescription = null,
                    modifier = Modifier.matchParentSize()
                        .blur(28.dp),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
            Box(Modifier.matchParentSize().background(
                androidx.compose.ui.graphics.Brush.verticalGradient(listOf(
                    MaterialTheme.colorScheme.surface.copy(alpha = .55f),
                    MaterialTheme.colorScheme.surface.copy(alpha = .92f),
                    MaterialTheme.colorScheme.surface,
                ))))
            Column(Modifier.fillMaxWidth().padding(ReaderHierarchy.CARD_PADDING_DP.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (stacked) { cover(); details() }
                else Row(horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top) {
                    cover()
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp), content = details)
                }
            }
        }
    }
}

private fun readingPlainText(raw: String): String = try {
    // Defence for cached intros: never show a raw "@onclick:script" tail.
    val cleaned = raw.replace(Regex("@onclick:[^\\s<]+"), "")
    android.text.Html.fromHtml(cleaned.take(64 * 1024), android.text.Html.FROM_HTML_MODE_LEGACY).toString()
        .replace(Regex("@onclick:[^\\s]+"), "")
        .replace('\u00a0', ' ').replace(Regex("[\\t ]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n").trim()
} catch (_: Exception) { raw.replace(Regex("@onclick:[^\\s<]+"), "").take(64 * 1024).trim() }

private fun readingDetailMessage(error: Throwable): String {
    val message = error.message.orEmpty().trim()
    return if (message.length in 1..180 && !message.contains(Regex("(?i)(https?://|cookie|token|authorization|source-rule|source-library)")))
        "书籍信息暂未更新：$message" else "书籍信息加载失败，请重试；已保存书架与阅读进度保留。"
}


// 详情头图模糊走 Compose Modifier.blur（API<31 自动无模糊，渐变蒙层兜底）。
