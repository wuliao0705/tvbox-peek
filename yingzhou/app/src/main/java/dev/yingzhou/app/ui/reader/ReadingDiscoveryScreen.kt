package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzChip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.BookUrlMatch
import dev.yingzhou.app.reader.MergedSearchHit
import dev.yingzhou.app.reader.ReadingSourceSettings
import dev.yingzhou.app.reader.SearchHit
import dev.yingzhou.app.reader.SearchScope
import dev.yingzhou.app.reader.SearchScopePreferences
import dev.yingzhou.app.reader.SearchSourceInfo
import dev.yingzhou.app.reader.UrlSourceCandidate
import dev.yingzhou.app.reader.extractBookUrl
import dev.yingzhou.app.reader.matchBookUrl
import dev.yingzhou.app.reader.mergeSearchHits
import dev.yingzhou.app.reader.parseSourceGroups
import dev.yingzhou.app.reader.resolveSearchScope
import dev.yingzhou.app.reader.sanitizeSearchScope
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.account.ReadingActions
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

private data class DiscoveryPositionKey(val sourceId: String, val keyword: String, val category: String,
    val selections: Map<String, String>, val controls: Map<String, String>)

/** Keeps the discovery viewport while the detail screen temporarily replaces this composition. */
private object DiscoveryScreenMemory {
    private val positions = linkedMapOf<DiscoveryPositionKey, Pair<Int, Int>>()

    fun position(key: DiscoveryPositionKey): Pair<Int, Int>? = positions[key]

    fun savePosition(key: DiscoveryPositionKey, index: Int, offset: Int) {
        positions.remove(key)
        positions[key] = index.coerceAtLeast(0) to offset.coerceAtLeast(0)
        while (positions.size > 48) positions.remove(positions.keys.first())
    }
}

/**
 * 独立搜索的多源结果进程内记忆：进详情再返回不丢结果；单源范围也只活在这里，
 * 明确关闭搜索页时清空（不持久化）。明确关闭之外的重组靠它恢复。
 */
private object MultiSearchMemory {
    var keyword: String = ""
    var hits: List<MergedSearchHit<SourceSearchResult>> = emptyList()
    var done: Int = 0
    var total: Int = 0
    var failed: Int = 0
    var matched: Int = 0
    var singleSourceId: String? = null
    /** 续页游标：每源已成功页/重复连击/是否搜完，进详情返回仍可继续搜下一页。 */
    var cursors: Map<String, dev.yingzhou.app.reader.SearchContinueRules.SourceCursor> = emptyMap()
    fun clearResults() { keyword = ""; hits = emptyList(); done = 0; total = 0; failed = 0; matched = 0; cursors = emptyMap() }
    fun clearAll() { clearResults(); singleSourceId = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingDiscoveryScreen(vm: ReadingHubViewModel, settings: ReadingSourceSettings,
    onExit: () -> Unit, onSources: () -> Unit, onSelect: (SearchSource) -> Unit, onBook: (SourceSearchResult) -> Unit,
    // standaloneSearch=true 时本屏就是独立搜索界面（无底栏、带返回、搜索框常驻）；
    // 发现页里点搜索走 onOpenSearch 打开它，不再在发现页内展开搜索框。
    standaloneSearch: Boolean = false, onOpenSearch: () -> Unit = {}, onCloseSearch: () -> Unit = {}) {
    val state by vm.state.collectAsState()
    val readerOffline = dev.yingzhou.app.ui.rememberIsOffline()
    val shelfState by dev.yingzhou.app.reader.bookshelf.ReadingShelfStore.get(
        androidx.compose.ui.platform.LocalContext.current).state.collectAsState()
    // 在架索引随书架建一次，每卡 O(1) 查询（旧版每卡全表扫描+重算规范化，滚动掉帧）。
    val shelfIndex = remember(shelfState.books) { dev.yingzhou.app.reader.ShelfIndex(
        shelfState.books.map {
            dev.yingzhou.app.reader.ShelfIdentity(it.origin.sourceId, it.vod.vodId, it.vod.vodName, it.vod.author) }) }
    val source = state.selected
    val enabled = remember(state.sources, settings) { settings.enabledSources(state.sources) }
    val filters = remember(state.discover, state.classes) { discoveryFilters(state.discover, state.classes) }
    val menuItems = remember(state.discover, state.classes) { state.discover.ifEmpty {
        state.classes.map { DiscoverItem(it.typeId, it.typeName, it.typeId) }
    } }
    // 记住每个浏览面停在哪一栏：只随源重置。旧版 controlValues 一变（切频道/开关）
    // 就清空，浏览面切换总是跳回第一栏。
    val lastUrl = remember(source?.id) { mutableMapOf<Int, String>() }
    var fixedFacet by remember(source?.id, filters, state.category) { mutableStateOf<Int?>(null) }
    val active = filters.activeIndex(state.category, fixedFacet)
    val facet = filters.facets.getOrNull(active)
    val actionsOnly = facet != null && facet.entries.none { it.url.isNotBlank() }
    LaunchedEffect(state.category, active, filters) {
        facet?.entries?.firstOrNull { it.id == state.category && it.url.isNotBlank() }?.let { lastUrl[active] = it.url }
    }
    var picking by remember { mutableStateOf(false) }
    var menu by remember(source?.id) { mutableStateOf(false) }
    var login by remember(source?.id) { mutableStateOf(false) }
    var tools by remember(source?.id) { mutableStateOf(false) }
    var searching by rememberSaveable(source?.id, standaloneSearch) { mutableStateOf(standaloneSearch) }
    val uiContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val uiPrefs = remember(uiContext) { dev.yingzhou.app.reader.ReaderUiPreferences(uiContext) }
    var history by remember { mutableStateOf(uiPrefs.searchHistory) }
    val searchFocus = remember { FocusRequester() }
    var query by rememberSaveable(source?.id, state.keyword) { mutableStateOf(state.keyword) }
    val focus = LocalFocusManager.current
    val busy = state.refreshing || state.loading || state.loadingMore
    // ---- 独立搜索：范围三态 + 多源并发 + 同书合并（发现页内搜索仍走 VM 单源）----
    val uiScope = rememberCoroutineScope()
    val scopePrefs = remember(uiContext) { SearchScopePreferences(uiContext) }
    var searchScope by remember {
        mutableStateOf<SearchScope>(MultiSearchMemory.singleSourceId
            ?.let { SearchScope.Single(it) } ?: scopePrefs.load())
    }
    val sourceInfos = remember(enabled) { enabled.map {
        SearchSourceInfo(it.id, it.name, parseSourceGroups(it.groupName), it.searchable, enabled = true) } }
    // 目录就绪后剔除失效分组并回退；单源失效恢复上次持久范围，绝不把单源写进持久化。
    LaunchedEffect(standaloneSearch, state.loaded, sourceInfos) {
        if (standaloneSearch && state.loaded) {
            val sanitized = sanitizeSearchScope(searchScope, sourceInfos, catalogReady = true)
            if (sanitized != searchScope) {
                searchScope = if (searchScope is SearchScope.Single && sanitized is SearchScope.All) {
                    MultiSearchMemory.singleSourceId = null; scopePrefs.load()
                } else sanitized.also { scopePrefs.save(it) }
            }
        }
    }
    var multiKeyword by remember { mutableStateOf(if (standaloneSearch) MultiSearchMemory.keyword else "") }
    var multiHits by remember { mutableStateOf(if (standaloneSearch) MultiSearchMemory.hits else emptyList()) }
    var multiDone by remember { mutableIntStateOf(MultiSearchMemory.done) }
    var multiTotal by remember { mutableIntStateOf(MultiSearchMemory.total) }
    var multiFailed by remember { mutableIntStateOf(MultiSearchMemory.failed) }
    var multiMatched by remember { mutableIntStateOf(MultiSearchMemory.matched) }
    var multiCursors by remember { mutableStateOf(MultiSearchMemory.cursors) }
    var multiRunning by remember { mutableStateOf(false) }
    var multiJob by remember { mutableStateOf<Job?>(null) }
    var scopeSheet by remember { mutableIntStateOf(0) } // 1=分组多选 2=单源
    var mergedPick by remember { mutableStateOf<MergedSearchHit<SourceSearchResult>?>(null) }
    var pasteOpen by remember { mutableStateOf(false) }
    var pasteBusy by remember { mutableStateOf(false) }
    var pasteMessage by remember { mutableStateOf("") }
    var pasteAmbiguous by remember { mutableStateOf<Pair<String, BookUrlMatch.Ambiguous>?>(null) }
    fun rememberMulti() {
        MultiSearchMemory.keyword = multiKeyword; MultiSearchMemory.hits = multiHits
        MultiSearchMemory.done = multiDone; MultiSearchMemory.total = multiTotal
        MultiSearchMemory.failed = multiFailed; MultiSearchMemory.matched = multiMatched
        MultiSearchMemory.cursors = multiCursors
    }
    fun openUrlBook(url: String, candidate: UrlSourceCandidate): Boolean {
        val target = enabled.firstOrNull { it.id == candidate.id } ?: return false
        pasteOpen = false; pasteAmbiguous = null; pasteMessage = ""
        onBook(SourceSearchResult(Vod(vodId = url), target.snapshot))
        return true
    }
    fun matchPastedUrl(raw: String) {
        val url = extractBookUrl(raw)
        if (url == null) { pasteMessage = "没识别出有效网址，请粘贴书籍详情页链接"; return }
        pasteBusy = true; pasteMessage = ""
        uiScope.launch {
            try {
                val enabledIds = enabled.mapTo(hashSetOf()) { it.id }
                val legado = LegadoStore.records().values.map { record ->
                    UrlSourceCandidate(record.source.id, record.source.name, record.url,
                        runCatching { JSONObject(record.json).optString("bookUrlPattern") }.getOrDefault(""),
                        enabled = record.source.id in enabledIds)
                }
                val legadoIds = legado.mapTo(hashSetOf()) { it.id }
                val others = enabled.filter { it.id !in legadoIds }.map {
                    UrlSourceCandidate(it.id, it.name, it.snapshot.site?.api.orEmpty(), enabled = true)
                }
                when (val match = matchBookUrl(url, legado + others)) {
                    is BookUrlMatch.Matched ->
                        if (!openUrlBook(url, match.candidate)) pasteMessage = "命中的书源已禁用或移除，请先启用它"
                    is BookUrlMatch.Ambiguous -> pasteAmbiguous = url to match
                    is BookUrlMatch.None -> pasteMessage = match.reason
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { pasteMessage = "反查书源失败，请重试" }
            finally { pasteBusy = false }
        }
    }
    // 多源搜索一轮：首搜与续页共用。每源按自己的游标请求下一页，
    // 失败不推进页码（下次继续重试同一页），空页/无下一页/重复页连击
    // 两次搜完。合并去重同源同 id，续页重复书不重复出现。
    fun fetchMultiPages(word: String, targets: List<SearchSource>,
        collected: MutableList<SearchHit<SourceSearchResult>>) {
        multiRunning = targets.isNotEmpty()
        rememberMulti()
        if (targets.isEmpty()) return
        val gate = Semaphore(6)
        multiJob = uiScope.launch {
            try {
                targets.map { target -> launch {
                    gate.withPermit {
                        val cursor = multiCursors[target.id]
                            ?: dev.yingzhou.app.reader.SearchContinueRules.SourceCursor()
                        val requestPage = cursor.nextPage() ?: run {
                            multiDone++; rememberMulti(); return@withPermit
                        }
                        val page = try {
                            val snapshot = if (target.snapshot.kind == "PYTHON" &&
                                target.snapshot.pythonPath.isBlank() && target.snapshot.site != null) {
                                target.snapshot.copy(pythonPath = withTimeoutOrNull(15_000) {
                                    dev.yingzhou.app.AppGraph.content.subscriptions
                                        .pythonPath(requireNotNull(target.snapshot.site))
                                }.orEmpty())
                            } else target.snapshot
                            val resolver = RecommendationResolver(snapshot)
                            try { withTimeoutOrNull(25_000) { resolver.search(word, requestPage) } }
                            finally { runCatching { resolver.close() } }
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { null }
                        if (page == null) multiFailed++
                        else {
                            val seen = collected.filter { it.sourceId == target.id }
                                .mapTo(hashSetOf()) { it.bookId }
                            val fresh = page.list.filter { it.vodId.isNotBlank() }
                            collected += fresh.map { vod ->
                                SearchHit(target.id, target.name, vod.vodId, vod.vodName, vod.author,
                                    richness = (if (vod.vodPic.isNotBlank()) 2 else 0) +
                                        (if (vod.author.isNotBlank()) 1 else 0) +
                                        (if (vod.vodContent.isNotBlank()) 1 else 0) +
                                        (if (vod.latest.isNotBlank()) 1 else 0),
                                    payload = SourceSearchResult(vod, target.snapshot))
                            }
                            multiHits = mergeSearchHits(collected)
                            multiCursors = multiCursors + (target.id to
                                dev.yingzhou.app.reader.SearchContinueRules.afterPage(
                                    cursor, requestPage, fresh.isEmpty(),
                                    page.hasNext(requestPage),
                                    fresh.count { it.vodId !in seen }))
                        }
                        multiDone++
                        rememberMulti()
                    }
                } }.forEach { it.join() }
            } finally {
                multiRunning = false
                rememberMulti()
            }
        }
    }
    fun runMultiSearch(word: String) {
        multiJob?.cancel()
        val resolved = resolveSearchScope(searchScope, sourceInfos)
        val byId = enabled.associateBy { it.id }
        val targets = resolved.sourceIds.mapNotNull { byId[it] }
        multiKeyword = word; multiHits = emptyList(); multiDone = 0
        multiTotal = targets.size; multiFailed = 0; multiMatched = resolved.matched
        multiCursors = targets.associate { it.id to
            dev.yingzhou.app.reader.SearchContinueRules.SourceCursor() }
        fetchMultiPages(word, targets, mutableListOf())
    }
    /** 继续搜下一页：只对没搜完的源按各自游标续页，结果并入现有合并条。 */
    fun continueMultiSearch() {
        if (multiRunning || multiKeyword.isEmpty()) return
        val byId = enabled.associateBy { it.id }
        val targets = multiCursors.filterValues { it.nextPage() != null }
            .keys.mapNotNull { byId[it] }
        if (targets.isEmpty()) return
        multiDone = 0; multiTotal = targets.size; multiMatched = targets.size
        multiFailed = 0
        fetchMultiPages(multiKeyword, targets,
            multiHits.flatMap { it.hits }.toMutableList())
    }
    // Only an accepted search closes the box and enters history; a rejected one
    // (source not ready / not searchable / blank) keeps the query editable.
    fun submit(word: String) {
        val text = word.trim()
        if (text.isEmpty()) return
        // 整段就是网址（含裸域名路径）＝粘贴网址加书，不当关键词搜。
        if (standaloneSearch && text.none { it.isWhitespace() } && '/' in text &&
            extractBookUrl(text) != null) {
            focus.clearFocus(); pasteOpen = true; matchPastedUrl(text); return
        }
        if (standaloneSearch) {
            if (sourceInfos.none { it.usable }) return
            focus.clearFocus(); uiPrefs.recordSearch(text); history = uiPrefs.searchHistory
            runMultiSearch(text)
        } else if (vm.search(text)) {
            focus.clearFocus(); searching = false
            uiPrefs.recordSearch(text); history = uiPrefs.searchHistory
        }
    }
    // 独立搜索页里清空只清词与结果、留在本页；关闭整页走 onCloseSearch（工作区负责还原发现列表）。
    fun clear() {
        if (!standaloneSearch) searching = false
        query = ""; focus.clearFocus()
        multiJob?.cancel(); multiRunning = false
        multiKeyword = ""; multiHits = emptyList(); multiDone = 0; multiTotal = 0
        multiFailed = 0; multiMatched = 0; multiCursors = emptyMap()
        MultiSearchMemory.clearResults()
        vm.clearSearch()
    }
    fun closeStandalone() {
        multiJob?.cancel(); multiRunning = false
        MultiSearchMemory.clearAll()
        query = ""; focus.clearFocus(); onCloseSearch()
    }
    BackHandler(enabled = (standaloneSearch || searching || state.keyword.isNotEmpty()) && !menu && !picking && !login && !tools) {
        if (standaloneSearch) closeStandalone() else clear()
    }
    val revision by ReadingActions.revision.collectAsState()
    var observedRevision by remember { mutableLongStateOf(revision) }
    LaunchedEffect(revision) {
        if (revision != observedRevision) {
            observedRevision = revision
            if (source != null && source.id == ReadingActions.changedSource) vm.refreshMenu()
        }
    }
    // Empty loading layouts must never clamp or overwrite a saved book position.
    val positionKey = remember(source?.id, state.keyword, state.category, state.selections, state.controlValues, filters) {
        DiscoveryPositionKey(source?.id.orEmpty(), state.keyword, state.category, state.selections.toMap(), state.controlValues.filterKeys { key -> filters.inline.any { it.title == key && it.type in setOf("select", "toggle") } })
    }
    val hasResults = state.books.isNotEmpty()
    var twoColumns by rememberSaveable { mutableStateOf(uiPrefs.discoveryTwoColumns) }
    val gridAllowed = discoveryCanGrid(LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
    val displayGrid = twoColumns && gridAllowed
    val list = key(positionKey, hasResults) {
        val saved = remember { if (hasResults) DiscoveryScreenMemory.position(positionKey) else null }
        rememberLazyGridState(
            initialFirstVisibleItemIndex = saved?.first ?: 0,
            initialFirstVisibleItemScrollOffset = saved?.second ?: 0,
        )
    }
    if (hasResults) DisposableEffect(positionKey, list) {
        onDispose {
            if (list.layoutInfo.totalItemsCount > 0) {
                DiscoveryScreenMemory.savePosition(positionKey, list.firstVisibleItemIndex,
                    list.firstVisibleItemScrollOffset)
            }
        }
    }
    SideEffect { if (uiPrefs.discoveryTwoColumns != twoColumns) uiPrefs.discoveryTwoColumns = twoColumns }
    if ((!actionsOnly || state.keyword.isNotEmpty()) && state.canAppendDiscovery() && !state.refreshing) LaunchedEffect(list, source?.id, state.category, state.keyword, state.page) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == "footer" } }.first { it }; vm.more()
    }
    fun choose(item: DiscoverItem, value: String?) {
        fixedFacet = null
        if (item.url.isNotBlank() && item.id.startsWith("cat:") && (item.action.isBlank() || item.type in setOf("", "url"))) { menu = false; searching = false; focus.clearFocus(); vm.category(item.id); if (standaloneSearch) closeStandalone() }
        else vm.discoverAction(item, value)
    }
    val showTools: () -> Unit = { tools = true }
    val hasSearch = source?.searchable == true
    val allowFilter = state.ready && !state.refreshing && state.keyword.isEmpty() && !(state.loading && state.category.isBlank())
    val account = source?.snapshot?.kind == "LEGADO" &&
        (state.hasLogin || source.id == dev.yingzhou.app.reader.legado.account.AliceSite.SOURCE)
    val fullMenu = { if (menuItems.isNotEmpty()) menu = true else tools = true }
    val isResult = state.keyword.isNotEmpty()
    // 独立搜索的多源结果激活时，结果区只显示合并条，发现列表与单源错误行让位。
    val multiActive = standaloneSearch && multiKeyword.isNotEmpty()
    val inlineFilters = !searching && !isResult && !multiActive
    val columnHeight = LocalConfiguration.current.screenHeightDp
    val pin = columnHeight >= 500 && LocalDensity.current.fontScale < 1.55f
    val changeFacet: (Int) -> Unit = { index ->
        if (index != active && index in filters.facets.indices) {
            val target = filters.facets[index].target(lastUrl[index])
            if (target == null) fixedFacet = index else choose(target, null)
        }
    }
    val filterStrip: @Composable () -> Unit = {
        if (inlineFilters)
            SourceFilterStrip(filters, state.controlValues, active, state.category, allowFilter, ::choose,
                twoColumns, gridAllowed, { twoColumns = it }, changeFacet)
    }
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        Column {
            TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    if (standaloneSearch) IconButton(onClick = { closeStandalone() }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回")
                    }
                }, title = {
                if (standaloneSearch) Text("搜索", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                else DiscoveryTitle(source?.name, true, { picking = true }, fullMenu)
            }, actions = {
                // 独立搜索的范围在搜索框下方的范围行里选，不再用顶栏单源按钮误导。
                if (standaloneSearch) IconButton(onClick = { pasteMessage = ""; pasteOpen = true }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("link"), "粘贴网址加书")
                }
                if (hasSearch && !standaloneSearch) IconButton(onOpenSearch) {
                    Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索当前书源")
                }
                // Archive 顶栏账号直达：有登录能力的源不用再进「更多」菜单找登录。
                if (account && !standaloneSearch) IconButton(onClick = { login = true }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("user"), "登录与书源设置")
                }
                if (filters.hasAz && !isResult && !searching) key(source?.id) {
                    AzFilter(filters.facets, active, allowFilter, changeFacet)
                }
                Box {
                    IconButton(showTools) { Icon(dev.yingzhou.app.ui.appGlyph("more"), "更多发现操作") }
                    DropdownMenu(expanded = tools, onDismissRequest = { tools = false }) {
                        if (busy) DropdownMenuItem(text = { Text("取消加载") }, onClick = { tools = false; vm.cancelLoading() })
                        DropdownMenuItem(text = { Text("全部分类与筛选") }, enabled = menuItems.isNotEmpty(),
                            onClick = { tools = false; menu = true })
                        // 以偏好本身为准切换：窄屏/大字体时双列被临时压成列表，
                        // 仍须能关掉偏好，否则恢复宽屏后又突然变双列且菜单里关不掉。
                        DropdownMenuItem(text = { Text(if (twoColumns) "切换到列表" else "切换到双列书卡") },
                            enabled = gridAllowed || twoColumns, onClick = { tools = false; twoColumns = !twoColumns })
                        DropdownMenuItem(text = { Text("刷新书目") }, enabled = !busy && source != null,
                            onClick = { tools = false; vm.retryList() })
                        DropdownMenuItem(text = { Text("刷新发现菜单") }, enabled = !busy && source != null,
                            onClick = { tools = false; vm.refreshMenu() })
                        if (account) DropdownMenuItem(text = { Text("登录与书源设置") },
                            onClick = { tools = false; login = true })
                        DropdownMenuItem(text = { Text("管理与导入书源") }, onClick = { tools = false; onSources() })
                    }
                }
            })
            if (searching && (hasSearch || standaloneSearch)) {
                LaunchedEffect(Unit) { searchFocus.requestFocus() }
                OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .heightIn(min = 52.dp).focusRequester(searchFocus), singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(if (standaloneSearch) "搜索书籍，或粘贴详情页网址" else "搜索当前书源") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (query.isNotBlank() && (standaloneSearch || state.ready)) submit(query) }),
                    trailingIcon = { IconButton({ submit(query) },
                        enabled = query.isNotBlank() && (standaloneSearch || state.ready)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("search"), "提交搜索")
                    } }, colors = yzOutlinedTextFieldColors())
            }
            if (standaloneSearch) {
                if (sourceInfos.none { it.usable }) {
                    dev.yingzhou.app.ui.InlineEmptyState(
                        "没有启用且可搜的书源", "导入或启用书源后就能在这里搜索。",
                        icon = dev.yingzhou.app.ui.appGlyph("book"),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        actionLabel = "去书源管理", onAction = onSources)
                } else SearchScopeRow(searchScope, sourceInfos,
                    onAll = {
                        searchScope = SearchScope.All
                        MultiSearchMemory.singleSourceId = null
                        scopePrefs.save(SearchScope.All)
                    },
                    onPickGroups = { scopeSheet = 1 },
                    onPickSingle = { scopeSheet = 2 },
                    onPasteUrl = { pasteMessage = ""; pasteOpen = true })
            }
            if (searching && (hasSearch || standaloneSearch) && history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("搜索历史", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    history.forEach { word ->
                        YzChip(word, selected = false, onClick = { query = word; submit(word) })
                    }
                    TextButton(onClick = { uiPrefs.searchHistory = emptyList(); history = emptyList() }) {
                        Text("清空")
                    }
                }
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
        if (pin) filterStrip()
        LazyVerticalGrid(columns = GridCells.Fixed(readerDiscoveryColumns(LocalConfiguration.current.screenWidthDp, displayGrid, LocalDensity.current.fontScale)), state = list,
            modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (!pin) fullRow("filters") { Column { filterStrip() } }
            if (multiActive) fullRow("multiKeyword") {
                Column(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("“$multiKeyword” · ${multiHits.size} 本", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (multiRunning) TextButton(onClick = { multiJob?.cancel() }) { Text("停止搜索") }
                        TextButton(onClick = { clear() }) { Text("清空搜索") }
                    }
                    val progress = buildString {
                        append(if (multiRunning) "正在搜索 $multiDone/$multiTotal 个源"
                            else "已搜 $multiDone/$multiTotal 个源")
                        if (multiFailed > 0) append(" · $multiFailed 个源无响应")
                        if (multiMatched > multiTotal) append(" · 范围内共 $multiMatched 源，仅搜前 $multiTotal 个")
                        val maxPage = multiCursors.values.maxOfOrNull { it.lastPage } ?: 0
                        if (maxPage > 1) append(" · 已搜到第 $maxPage 页")
                        append(" · 同书多源已合并")
                    }
                    Text(progress, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (multiRunning) LinearProgressIndicator(
                        progress = { if (multiTotal > 0) multiDone.toFloat() / multiTotal else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            } else if (state.keyword.isNotEmpty()) fullRow("keyword") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("“${state.keyword}” 的结果", Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { clear() }) { Text(if (standaloneSearch) "清空搜索" else "返回发现") }
                }
            } else {
                if (state.filters.isNotEmpty()) fullRow("sourceFilters") {
                    dev.yingzhou.app.ui.home.VideoFilterPanel(state.filters, state.selections, vm::filter, vm::clearFilters)
                }
            }
            if (readerOffline) fullRow("offline") { dev.yingzhou.app.ui.YzOfflineBanner() }
            if (!multiActive && (state.loading || state.refreshing)) fullRow("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (!multiActive && state.snapshotSavedAt > 0 && state.books.isNotEmpty()) fullRow("snapshot") {
                Text(if (state.loading || state.refreshing) "显示上次保存的书单，正在刷新…"
                    else "显示上次保存的书单，刷新成功后更新",
                    Modifier.padding(vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // 分层错误隔离：目录/菜单/书单各一行各重试；书单层错误落在分页游标处
            // （有书时在书单下方），其余层在书单上方，已加载书单保留不清空。
            val errorRows = discoveryErrorRows(state)
            val topErrorRows = errorRows.filter { it.layer != DiscoveryErrorLayer.LIST || state.books.isEmpty() }
            val bottomListError = errorRows.firstOrNull {
                it.layer == DiscoveryErrorLayer.LIST && state.books.isNotEmpty() }
            val sourceFailure = errorRows.any { it.layer != DiscoveryErrorLayer.LIST }
            val showRecovery = sourceFailure || (!busy && state.books.isEmpty())
            fun retryLayer(layer: DiscoveryErrorLayer) {
                when (layer) {
                    DiscoveryErrorLayer.CATALOG -> vm.retryCatalog()
                    DiscoveryErrorLayer.MENU -> vm.retryMenu()
                    DiscoveryErrorLayer.LIST -> vm.retryList()
                }
            }
            fun errorRow(row: DiscoveryErrorRow, key: String) = fullRow(key) {
                DiscoveryErrorRowView(row, state, busy, ::retryLayer) { login = true }
            }
            if (!multiActive) topErrorRows.forEach { row -> errorRow(row, "error-${row.layer}") }
            fun recovery() = fullRow("recovery") {
                DiscoveryRecovery(state, enabled.isEmpty(), busy, onSources,
                    retry = vm::retry,
                    onCategory = { id ->
                        focus.clearFocus()
                        query = ""
                        vm.category(id)
                    },
                    onMenu = { menu = true }, onLogin = { login = true },
                    onSearch = { if (standaloneSearch) searching = true else onOpenSearch() }, onPick = { picking = true })
            }
            if (!multiActive && showRecovery) recovery()
            if (!multiActive && actionsOnly && !isResult) {
                fullRow("actions") {
                    Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(facet?.title.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("点上方操作，或用 A^Z 选择其他栏目", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                bottomListError?.let { row -> errorRow(row, "error-list-bottom") }
            } else if (multiActive) {
            items(multiHits, key = { "merged:${it.primary.sourceId}\u0000${it.primary.bookId}" },
                contentType = { "book" }) { merged ->
                val book = merged.primary.payload.vod
                val open: () -> Unit = {
                    if (merged.sourceCount > 1) mergedPick = merged else onBook(merged.primary.payload)
                }
                val onShelf = merged.hits.any { hit -> shelfIndex.contains(
                    dev.yingzhou.app.reader.ShelfIdentity(hit.sourceId, hit.bookId, hit.name, hit.author)) }
                val sourceLabel = if (merged.sourceCount > 1)
                    "${merged.sourceCountLabel}：${merged.sourceNames.joinToString("、")}" else ""
                if (displayGrid) DiscoveryBookCard(book, merged.primary.sourceName, open, onShelf, sourceLabel)
                else DiscoveryBook(book, merged.primary.sourceName, open, onShelf, sourceLabel)
            }
            if (multiHits.isNotEmpty() && multiCursors.isNotEmpty()) fullRow("multiContinue") {
                val remaining = dev.yingzhou.app.reader.SearchContinueRules
                    .remaining(multiCursors.values)
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center) {
                    when {
                        multiRunning -> Text("正在搜索下一页…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        remaining > 0 -> TextButton(onClick = { continueMultiSearch() }) {
                            Text("继续搜下一页（还有 $remaining 个源）")
                        }
                        else -> Text("已搜完所有源的分页",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (!multiRunning && multiHits.isEmpty()) fullRow("multiEmpty") {
                Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (multiTotal == 0) "当前范围没有可搜的源" else "没有搜到“$multiKeyword”",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(if (multiTotal == 0) "换个搜索范围，或去书源管理启用更多书源。"
                        else "已搜 $multiDone 个源" +
                            (if (multiFailed > 0) "（$multiFailed 个无响应）" else "") +
                            "，可换范围或换关键词再试。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (multiTotal == 0) {
                            TextButton(onClick = onSources, modifier = Modifier.heightIn(min = 48.dp)) { Text("去书源管理") }
                        } else {
                            TextButton(onClick = { runMultiSearch(multiKeyword) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("重新搜索") }
                            TextButton(onClick = onSources, modifier = Modifier.heightIn(min = 48.dp)) { Text("书源管理") }
                        }
                    }
                }
            }
            } else {
            itemsIndexed(state.books, key = { _, book -> "book:${book.vodId}" },
                contentType = { _, _ -> "book" }) { index, book ->
                val open: () -> Unit = { vm.target(book)?.let(onBook) }
                val onShelf = shelfIndex.contains(
                    dev.yingzhou.app.reader.ShelfIdentity(source?.id.orEmpty(), book.vodId, book.vodName, book.author))
                if (displayGrid) DiscoveryBookCard(book, source?.name.orEmpty(), open, onShelf)
                // 序号徽章只属于榜单/分类浏览；搜索结果不是排名，不标号。
                else DiscoveryBook(book, source?.name.orEmpty(), open, onShelf,
                    rank = if (state.keyword.isEmpty()) index else -1)
            }
            bottomListError?.let { row -> errorRow(row, "error-list-bottom") }
            if (state.books.isNotEmpty() && state.listError.isEmpty()) fullRow("footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    if (state.hasMore) TextButton(vm::more, enabled = state.canAppendDiscovery()) { Text(if (state.loadingMore) "正在加载…" else "加载下一页") }
                    else Text("已经到底了", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
        }
        }
    }
    if (menu && menuItems.isNotEmpty()) DiscoverMenuSheet(menuItems, state.controlValues, state.ready && !state.refreshing, { menu = false }, ::choose,
        { menu = false; vm.refreshMenu() }, state.category)
    if (picking) ReadingSourcePicker(enabled, source?.id, { picking = false }, onSources) { item ->
        query = ""; searching = standaloneSearch; focus.clearFocus(); picking = false; if (item.id != source?.id) onSelect(item)
    }
    if (login && source?.snapshot?.kind == "LEGADO") ReadingLoginDialog(source.id, source.name) { login = false }
    if (scopeSheet == 1) SearchGroupPickerSheet(sourceInfos,
        current = (searchScope as? SearchScope.Groups)?.names.orEmpty(),
        dismiss = { scopeSheet = 0 }) { picked ->
        scopeSheet = 0
        MultiSearchMemory.singleSourceId = null
        searchScope = if (picked.isEmpty()) SearchScope.All else SearchScope.Groups(picked)
        scopePrefs.save(searchScope)
    }
    if (scopeSheet == 2) SearchSinglePickerSheet(sourceInfos,
        currentId = (searchScope as? SearchScope.Single)?.sourceId,
        dismiss = { scopeSheet = 0 }) { picked ->
        scopeSheet = 0
        // 单源只进进程记忆，不写持久化；关闭搜索页即恢复上次范围。
        searchScope = SearchScope.Single(picked.id)
        MultiSearchMemory.singleSourceId = picked.id
    }
    if (pasteOpen) PasteBookUrlDialog(pasteBusy, pasteMessage,
        dismiss = { pasteOpen = false; pasteMessage = "" }) { raw -> matchPastedUrl(raw) }
    pasteAmbiguous?.let { (url, match) ->
        BookUrlAmbiguousSheet(match, dismiss = { pasteAmbiguous = null }) { candidate ->
            if (!openUrlBook(url, candidate)) {
                pasteAmbiguous = null; pasteMessage = "命中的书源已禁用或移除，请先启用它"
            }
        }
    }
    mergedPick?.let { merged ->
        MergedHitSourceSheet(merged, dismiss = { mergedPick = null }) { result, _ ->
            mergedPick = null; onBook(result)
        }
    }
}

private fun LazyGridScope.fullRow(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

/** 单层错误行：标明哪一层失败、只重试这一层；书单保留时明说书目是此前加载的。 */
@Composable
private fun DiscoveryErrorRowView(
    row: DiscoveryErrorRow, state: ReadingHubState, busy: Boolean,
    retryLayer: (DiscoveryErrorLayer) -> Unit, onLogin: () -> Unit,
) {
    val layerName = when (row.layer) {
        DiscoveryErrorLayer.CATALOG -> "书源列表"
        DiscoveryErrorLayer.MENU -> "分类菜单"
        DiscoveryErrorLayer.LIST -> "书单"
    }
    val retained = row.layer == DiscoveryErrorLayer.LIST && state.books.isNotEmpty() && state.page == 0
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)
        .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = .55f), RoundedCornerShape(12.dp))
        .padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$layerName：${row.message}", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            TextButton(onClick = { retryLayer(row.layer) }, enabled = !busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
        }
        if (retained) Text("以下为此前已加载的书目，刷新成功后更新",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
        // 登录失效类错误直接给登录入口，不让用户猜。
        if (state.hasLogin && dev.yingzhou.app.reader.legado.account.LoginFormRules.authExpired(row.message)) {
            TextButton(onClick = onLogin, modifier = Modifier.heightIn(min = 48.dp)) { Text("重新登录") }
        }
    }
}

@Composable
private fun DiscoveryRecovery(
    state: ReadingHubState, noSources: Boolean, busy: Boolean, onSources: () -> Unit,
    retry: () -> Unit, onCategory: (String) -> Unit,
    onMenu: () -> Unit, onLogin: () -> Unit, onSearch: () -> Unit, onPick: () -> Unit,
) {
    val available = state.discover.isNotEmpty() || state.classes.isNotEmpty()
    val alternatives = remember(state.classes, state.category, state.keyword) {
        state.classes.filter { it.typeName.isNotBlank() && (state.keyword.isNotEmpty() || it.typeId != state.category) }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)
        .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surfaceContainerLow), RoundedCornerShape(12.dp))
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // 错误文案由分层错误行承担；这里只在无错误时给空发现诊断。
        if (discoveryErrorRows(state).isEmpty()) {
            // 空发现诊断：区分关闭发现/无菜单/只有控件/缺 ruleExplore/栏目为空，不白屏。
            val diagnosis = dev.yingzhou.app.reader.legado.DiscoveryVisibilityRules.diagnose(
                dev.yingzhou.app.reader.legado.DiscoveryFacts(
                    hasSources = !noSources,
                    exploreDeclared = state.exploreDeclared,
                    exploreEnabled = state.exploreEnabled,
                    ruleExploreDeclared = state.ruleExploreDeclared,
                    menuCount = state.discover.size,
                    menuUrlCount = state.discover.count { it.url.isNotBlank() },
                    menuControlCount = state.discover.count { it.interactive && it.url.isBlank() },
                    classCount = state.classes.size,
                    bookCount = state.books.size,
                    keyword = state.keyword,
                    hasLogin = state.hasLogin,
                    searchable = state.selected?.searchable == true,
                    busy = busy))
            RecoveryMessage(diagnosis.message.ifBlank { "当前栏目暂无书目" }, false, busy, retry)
        }
        if (noSources) {
            TextButton(onClick = onSources, modifier = Modifier.heightIn(min = 48.dp)) { Text("导入或管理书源") }
            return@Column
        }
        if (alternatives.isNotEmpty() && state.ready) {
            Text("试试本书源的其他分类", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            key(state.selected?.id, state.category, state.keyword) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(alternatives, key = { it.typeId }) { category ->
                        YzChip(category.typeName, selected = false, onClick = { onCategory(category.typeId) }, enabled = !busy,
                            modifier = Modifier.widthIn(max = 180.dp))
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (available) TextButton(onClick = onMenu, modifier = Modifier.heightIn(min = 48.dp)) { Text("全部分类") }
            if (state.hasLogin) TextButton(onClick = onLogin, modifier = Modifier.heightIn(min = 48.dp)) { Text("登录与设置") }
            if (state.selected?.searchable == true && state.keyword.isEmpty()) {
                TextButton(onClick = onSearch, modifier = Modifier.heightIn(min = 48.dp)) { Text("搜索当前书源") }
            }
            TextButton(onClick = onPick, modifier = Modifier.heightIn(min = 48.dp)) { Text("切换书源") }
        }
    }
}

@Composable
private fun RecoveryMessage(message: String, error: Boolean, busy: Boolean, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        TextButton(onClick = retry, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("重试") }
    }
}

@Composable
private fun DiscoveryBookCard(book: Vod, source: String, open: () -> Unit, onShelf: Boolean = false,
    sourceCountLabel: String = "") {
    // 双列书卡（豆瓣式）：无卡面底色，封面+标题+作者+一行事实，靠留白分层。
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .border(1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f),
            RoundedCornerShape(14.dp))
        .clickable(onClick = open)
        .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // 角标压封面（在架左上、多源右下）：不再占标题下整行，双列等高。
        val (shelfBadge, sourceBadge) =
            ReaderZoneUpgrade.discoveryCoverBadges(onShelf, sourceCountLabel)
        Box {
            ReadingCover(book.vodPic, book.vodName, Modifier.fillMaxWidth().aspectRatio(.75f), book.vodPicHeaders)
            if (shelfBadge.isNotBlank()) Surface(
                Modifier.align(Alignment.TopStart).padding(6.dp),
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primary) {
                Text(shelfBadge, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            if (sourceBadge.isNotBlank()) Surface(
                Modifier.align(Alignment.BottomEnd).padding(6.dp),
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.scrim.copy(alpha = .62f)) {
                Text(sourceBadge, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = androidx.compose.ui.graphics.Color.White,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
        Text(book.vodName, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val info = readingFacts(book, source, remember(book.contentType, book.typeName) { readingFormat(book) })
        val meta = ReaderZoneUpgrade.discoveryMeta(book.author, info, book.latest, book.updateTime)
        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DiscoveryBook(book: Vod, source: String, open: () -> Unit, onShelf: Boolean = false,
    sourceCountLabel: String = "", rank: Int = -1) {
    // 发现大卡（微信读书式层级）：标题横贯卡顶（序号徽章+书名+在架标），
    // 下左大封面、右作者/标签/简介/最新章，与普通列表拉开层级。
    val c = MaterialTheme.colorScheme
    val (coverW, coverH) = dev.yingzhou.app.reader.discoveryCoverSizeDp(
        androidx.compose.ui.platform.LocalDensity.current.fontScale)
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(14.dp))
            .clickable(onClick = open),
        shape = RoundedCornerShape(14.dp),
        color = c.surfaceVariant.copy(alpha = .38f),
        border = androidx.compose.foundation.BorderStroke(1.dp,
            c.outlineVariant.copy(alpha = .55f)),
    ) {
        Column(Modifier.padding(ReaderHierarchy.CARD_PADDING_DP.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rank >= 0) Box(
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .background(if (rank < 3) c.primary else c.surfaceContainerHigh)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(dev.yingzhou.app.reader.rankBadgeLabel(rank),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (rank < 3) c.onPrimary else c.onSurfaceVariant)
                }
                Text(book.vodName, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                if (onShelf) Text("已在书架", style = MaterialTheme.typography.labelSmall,
                    color = c.primary, fontWeight = FontWeight.SemiBold)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReadingCover(book.vodPic, book.vodName,
                    Modifier.width(coverW.dp).height(coverH.dp), book.vodPicHeaders)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val format = remember(book.contentType, book.typeName) { readingFormat(book) }
                    // 大卡信息层级：作者 · 字数 · 状态一行（源没给的不编），
                    // 格式标签只在非文字时补（漫画/音频等需要区分）。
                    val byline = ReaderHierarchy.metaLine(listOf(readingCardMetaLine(book),
                        format.label.takeIf { it.isNotBlank() && it != "文字" }))
                    if (byline.isNotBlank()) Text(byline,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
                    if (sourceCountLabel.isNotBlank()) Text(sourceCountLabel,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = c.primary,
                        fontWeight = FontWeight.SemiBold)
                    val metaParts = byline.split(" · ").toSet()
                    val tags = readingCardTags(book)
                        .filter { it.isNotBlank() && it != format.label && it !in metaParts }
                        .distinct().take(4)
                    // 标签行不横滚：卡内横滚与列表纵滚抢手势，超宽直接裁掉。
                    if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tags.forEach { tag ->
                            Surface(shape = RoundedCornerShape(999.dp), color = c.surfaceContainerHigh, border = androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant.copy(alpha = .55f))) {
                                Text(tag, Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = c.onSurfaceVariant)
                            }
                        }
                    }
                    if (book.vodContent.isNotBlank()) Text(remember(book.vodContent) {
                        ReaderHierarchy.cleanIntro(android.text.Html.fromHtml(
                            book.vodContent.take(1000),
                            android.text.Html.FROM_HTML_MODE_LEGACY).toString())
                    }, maxLines = 3, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = ReaderHierarchy.INTRO_SP.sp,
                            lineHeight = ReaderHierarchy.INTRO_LINE_SP.sp),
                        color = c.onSurfaceVariant)
                    val foot = listOf(
                        book.latest.takeIf { it.isNotBlank() }?.let { "最新 · $it" }.orEmpty(),
                        book.updateTime,
                    ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                    if (foot.isNotBlank()) Text(foot,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
                }
            }
        }
    }
}
