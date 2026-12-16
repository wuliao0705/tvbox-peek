package dev.yingzhou.app.ui.reader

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.ReadingSourceSettings
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.reader.legado.account.ReadingActions
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.flow.first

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingDiscoveryScreen(vm: ReadingHubViewModel, settings: ReadingSourceSettings,
    onExit: () -> Unit, onSources: () -> Unit, onSelect: (SearchSource) -> Unit, onBook: (SourceSearchResult) -> Unit,
    // standaloneSearch=true 时本屏就是独立搜索界面（无底栏、带返回、搜索框常驻）；
    // 发现页里点搜索走 onOpenSearch 打开它，不再在发现页内展开搜索框。
    standaloneSearch: Boolean = false, onOpenSearch: () -> Unit = {}, onCloseSearch: () -> Unit = {}) {
    val state by vm.state.collectAsState()
    val source = state.selected
    val enabled = remember(state.sources, settings) { settings.enabledSources(state.sources) }
    val filters = remember(state.discover, state.classes) { discoveryFilters(state.discover, state.classes) }
    val menuItems = remember(state.discover, state.classes) { state.discover.ifEmpty {
        state.classes.map { DiscoverItem(it.typeId, it.typeName, it.typeId) }
    } }
    val lastUrl = remember(source?.id, state.controlValues) { mutableMapOf<Int, String>() }
    var fixedFacet by remember(source?.id, filters, state.controlValues, state.category) { mutableStateOf<Int?>(null) }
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
    // Only an accepted search closes the box and enters history; a rejected one
    // (source not ready / not searchable / blank) keeps the query editable.
    val submit = { if (vm.search(query)) { focus.clearFocus(); if (!standaloneSearch) searching = false
        uiPrefs.recordSearch(query); history = uiPrefs.searchHistory } }
    // 独立搜索页里清空只清词与结果、留在本页；关闭整页走 onCloseSearch（工作区负责还原发现列表）。
    val clear = { if (!standaloneSearch) searching = false; query = ""; focus.clearFocus(); vm.clearSearch() }
    BackHandler(enabled = (standaloneSearch || searching || state.keyword.isNotEmpty()) && !menu && !picking && !login && !tools) {
        if (standaloneSearch) { query = ""; focus.clearFocus(); onCloseSearch() } else clear()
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
        if (item.url.isNotBlank() && item.id.startsWith("cat:") && (item.action.isBlank() || item.type in setOf("", "url"))) { menu = false; searching = false; focus.clearFocus(); vm.category(item.id); if (standaloneSearch) onCloseSearch() }
        else vm.discoverAction(item, value)
    }
    val showTools: () -> Unit = { tools = true }
    val hasSearch = source?.searchable == true
    val allowFilter = state.ready && !state.refreshing && state.keyword.isEmpty() && !(state.loading && state.category.isBlank())
    val account = source?.snapshot?.kind == "LEGADO" &&
        (state.hasLogin || source.id == dev.yingzhou.app.reader.legado.account.AliceSite.SOURCE)
    val fullMenu = { if (menuItems.isNotEmpty()) menu = true else tools = true }
    val isResult = state.keyword.isNotEmpty()
    val inlineFilters = !searching && !isResult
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
    Scaffold(containerColor = Color.Transparent, topBar = {
        Column {
            TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                navigationIcon = {
                    if (standaloneSearch) IconButton(onClick = { query = ""; focus.clearFocus(); onCloseSearch() }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("arrow"), "返回")
                    }
                }, title = {
                if (standaloneSearch) Text("搜索", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                else DiscoveryTitle(source?.name, true, { picking = true }, fullMenu)
            }, actions = {
                if (standaloneSearch) TextButton(onClick = { picking = true }) {
                    Text(source?.name ?: "选择书源", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 140.dp))
                    Icon(dev.yingzhou.app.ui.appGlyph("expand"), null, Modifier.size(18.dp))
                }
                if (hasSearch && !standaloneSearch) IconButton(onOpenSearch) {
                    Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索当前书源")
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
                        DropdownMenuItem(text = { Text(if (displayGrid) "切换到列表" else "切换到双列书卡") },
                            enabled = gridAllowed || displayGrid, onClick = { tools = false; twoColumns = !displayGrid })
                        DropdownMenuItem(text = { Text("刷新书目") }, enabled = !busy && source != null,
                            onClick = { tools = false; vm.retry() })
                        DropdownMenuItem(text = { Text("刷新发现菜单") }, enabled = !busy && source != null,
                            onClick = { tools = false; vm.refreshMenu() })
                        if (account) DropdownMenuItem(text = { Text("登录与书源设置") },
                            onClick = { tools = false; login = true })
                        DropdownMenuItem(text = { Text("管理与导入书源") }, onClick = { tools = false; onSources() })
                    }
                }
            })
            if (searching && hasSearch) {
                LaunchedEffect(Unit) { searchFocus.requestFocus() }
                OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .heightIn(min = 52.dp).focusRequester(searchFocus), singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text("搜索当前书源") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (state.ready && query.isNotBlank()) submit() }),
                    trailingIcon = { IconButton(submit, enabled = query.isNotBlank() && state.ready) {
                        Icon(dev.yingzhou.app.ui.appGlyph("search"), "提交搜索")
                    } })
            }
            if (standaloneSearch && !hasSearch) {
                Text("当前书源不支持搜索，点右上角切换书源", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (searching && hasSearch && history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("搜索历史", style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    history.forEach { word ->
                        SuggestionChip(onClick = { query = word; submit() }, label = { Text(word) })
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
        LazyVerticalGrid(columns = GridCells.Fixed(if (displayGrid) 2 else 1), state = list,
            modifier = Modifier.weight(1f).fillMaxWidth().imePadding(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
            if (!pin) fullRow("filters") { Column { filterStrip() } }
            if (state.keyword.isNotEmpty()) fullRow("keyword") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("“${state.keyword}” 的结果", Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(clear) { Text(if (standaloneSearch) "清空搜索" else "返回发现") }
                }
            } else {
                if (state.filters.isNotEmpty()) fullRow("sourceFilters") {
                    dev.yingzhou.app.ui.home.VideoFilterPanel(state.filters, state.selections, vm::filter, vm::clearFilters)
                }
            }
            if (state.loading || state.refreshing) fullRow("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val sourceFailure = (state.keyword.isEmpty() && state.menuError.isNotBlank()) || state.catalogError.isNotBlank()
            val showRecovery = sourceFailure || state.error.isNotBlank() || (!busy && state.books.isEmpty())
            // Keep source errors above existing results, and append failures at the pagination cursor.
            fun recovery() = fullRow("recovery") {
                DiscoveryRecovery(state, enabled.isEmpty(), busy, onSources,
                    retry = vm::retry, refreshCatalog = { vm.refreshSources() },
                    onCategory = { id ->
                        focus.clearFocus()
                        query = ""
                        vm.category(id)
                    },
                    onMenu = { menu = true }, onLogin = { login = true },
                    onSearch = { if (standaloneSearch) searching = true else onOpenSearch() }, onPick = { picking = true })
            }
            if (sourceFailure) recovery()
            if (actionsOnly && !isResult) fullRow("actions") {
                Column(Modifier.padding(vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(facet?.title.orEmpty(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("点上方操作，或用 A^Z 选择其他栏目", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
            items(state.books, key = { "book:${it.vodId}" }) { book ->
                val open: () -> Unit = { vm.target(book)?.let(onBook) }
                if (displayGrid) DiscoveryBookCard(book, source?.name.orEmpty(), open)
                else DiscoveryBook(book, source?.name.orEmpty(), open)
            }
            if (showRecovery && !sourceFailure) recovery()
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
}

private fun LazyGridScope.fullRow(key: String, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

@Composable
private fun DiscoveryRecovery(
    state: ReadingHubState, noSources: Boolean, busy: Boolean, onSources: () -> Unit,
    retry: () -> Unit, refreshCatalog: () -> Unit, onCategory: (String) -> Unit,
    onMenu: () -> Unit, onLogin: () -> Unit, onSearch: () -> Unit, onPick: () -> Unit,
) {
    val available = state.discover.isNotEmpty() || state.classes.isNotEmpty()
    val problem = if (state.keyword.isNotBlank()) state.listError else state.menuError.ifBlank { state.error }
    val alternatives = remember(state.classes, state.category, state.keyword) {
        state.classes.filter { it.typeName.isNotBlank() && (state.keyword.isNotEmpty() || it.typeId != state.category) }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)
        .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surfaceContainerLow), RoundedCornerShape(12.dp))
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (state.catalogError.isNotBlank()) {
            RecoveryMessage(state.catalogError, true, busy, refreshCatalog)
        }
        if (problem.isNotBlank()) {
            RecoveryMessage(problem, true, busy, retry)
            // 登录失效类错误直接给登录入口，不让用户猜。
            if (state.hasLogin && dev.yingzhou.app.reader.legado.account.LoginFormRules.authExpired(problem)) {
                TextButton(onClick = onLogin) { Text("重新登录") }
            }
        } else if (state.catalogError.isBlank()) {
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
            TextButton(onClick = onSources) { Text("导入或管理书源") }
            return@Column
        }
        if (alternatives.isNotEmpty() && state.ready) {
            Text("试试本书源的其他分类", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            key(state.selected?.id, state.category, state.keyword) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(alternatives, key = { it.typeId }) { category ->
                        SuggestionChip(onClick = { onCategory(category.typeId) }, enabled = !busy, label = {
                            Text(category.typeName, Modifier.widthIn(max = 152.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        })
                    }
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            if (available) TextButton(onClick = onMenu) { Text("全部分类") }
            if (state.hasLogin) TextButton(onClick = onLogin) { Text("登录与设置") }
            if (state.selected?.searchable == true && state.keyword.isEmpty()) {
                TextButton(onClick = onSearch) { Text("搜索当前书源") }
            }
            TextButton(onClick = onPick) { Text("切换书源") }
        }
    }
}

@Composable
private fun RecoveryMessage(message: String, error: Boolean, busy: Boolean, retry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        TextButton(onClick = retry, enabled = !busy) { Text("重试") }
    }
}

@Composable
private fun DiscoveryBookCard(book: Vod, source: String, open: () -> Unit) {
    // 双列书卡（豆瓣式）：无卡面底色，封面+标题+作者+一行事实，靠留白分层。
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = open)
        .padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ReadingCover(book.vodPic, book.vodName, Modifier.fillMaxWidth().aspectRatio(.75f), book.vodPicHeaders)
        Text(book.vodName, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val info = readingFacts(book, source, remember(book.contentType, book.typeName) { readingFormat(book) })
        val meta = listOf(info, book.latest.takeIf { it.isNotBlank() }?.let { "更新 · $it" } ?: book.updateTime)
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DiscoveryBook(book: Vod, source: String, open: () -> Unit) {
    // 单列榜单行（Archive 式）：左封面右文，行间细分隔线，不再套大圆角卡片。
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = open)
            .padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ReadingCover(book.vodPic, book.vodName, Modifier.width(72.dp).height(96.dp), book.vodPicHeaders)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(book.vodName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val format = remember(book.contentType, book.typeName) { readingFormat(book) }
                val byline = listOf(book.author, format.label).filter { it.isNotBlank() }
                    .distinct().joinToString(" · ")
                if (byline.isNotBlank()) Text(byline, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
                // 标签克制：灰底小字、最多 4 个，不与作者/格式行重复。
                val tags = readingCardTags(book).filter { it.isNotBlank() && it != format.label }
                    .distinct().take(4)
                if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tags.forEach { tag ->
                        Surface(shape = RoundedCornerShape(6.dp), color = c.surfaceContainerHigh) {
                            Text(tag, Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                color = c.onSurfaceVariant)
                        }
                    }
                }
                if (book.vodContent.isNotBlank()) Text(remember(book.vodContent) {
                    android.text.Html.fromHtml(book.vodContent.take(1000), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
                }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant)
                val foot = listOf(
                    book.latest.takeIf { it.isNotBlank() }?.let { "最新 · $it" }.orEmpty(),
                    book.updateTime,
                ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                if (foot.isNotBlank()) Text(foot, style = MaterialTheme.typography.labelSmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, color = c.onSurfaceVariant)
            }
        }
        HorizontalDivider(Modifier.padding(start = 84.dp), color = c.outlineVariant.copy(alpha = .4f))
    }
}
