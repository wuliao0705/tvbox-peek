package dev.yingzhou.app.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
    var twoColumns: Boolean = false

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
    initialSearching: Boolean = false, onSpace: () -> Unit = {}) {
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
    var searching by rememberSaveable(source?.id, initialSearching) { mutableStateOf(initialSearching) }
    val uiContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val uiPrefs = remember(uiContext) { dev.yingzhou.app.reader.ReaderUiPreferences(uiContext) }
    var history by remember { mutableStateOf(uiPrefs.searchHistory) }
    var railOverride by remember { mutableStateOf(uiPrefs.discoveryRail) }
    val searchFocus = remember { FocusRequester() }
    var query by rememberSaveable(source?.id, state.keyword) { mutableStateOf(state.keyword) }
    val focus = LocalFocusManager.current
    val busy = state.refreshing || state.loading || state.loadingMore
    val submit = { focus.clearFocus(); searching = false
        uiPrefs.recordSearch(query); history = uiPrefs.searchHistory; vm.search(query) }
    val clear = { searching = false; query = ""; focus.clearFocus(); vm.clearSearch() }
    BackHandler(enabled = (searching || state.keyword.isNotEmpty()) && !menu && !picking && !login && !tools) { clear() }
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
    var twoColumns by rememberSaveable { mutableStateOf(DiscoveryScreenMemory.twoColumns) }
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
    SideEffect { DiscoveryScreenMemory.twoColumns = twoColumns }
    if ((!actionsOnly || state.keyword.isNotEmpty()) && state.canAppendDiscovery() && !state.refreshing) LaunchedEffect(list, source?.id, state.category, state.keyword, state.page) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == "footer" } }.first { it }; vm.more()
    }
    fun choose(item: DiscoverItem, value: String?) {
        fixedFacet = null
        if (item.url.isNotBlank() && item.id.startsWith("cat:") && (item.action.isBlank() || item.type in setOf("", "url"))) { menu = false; searching = false; focus.clearFocus(); vm.category(item.id) }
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
            SourceFilterStrip(filters, state.controlValues, active, state.category, allowFilter, ::choose)
    }
    val railVisible = (railOverride ?: (filters.facets.size > 1)) &&
        !searching && !isResult && LocalConfiguration.current.screenWidthDp >= 360
    Scaffold(containerColor = Color.Transparent, topBar = {
        Column {
            TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent), title = {
                DiscoveryTitle(source?.name, true, { picking = true }, fullMenu)
            }, actions = {
                if (hasSearch) IconButton({ if (searching) clear() else searching = true }) {
                    Icon(dev.yingzhou.app.ui.appGlyph(if (searching) "close" else "search"),
                        if (searching) "关闭搜索" else "搜索当前书源")
                }
                if (filters.hasAz && !isResult && !searching) key(source?.id) {
                    AzFilter(filters.facets, active, allowFilter, changeFacet)
                }
                IconButton(onSpace) {
                    Icon(dev.yingzhou.app.ui.appGlyph("user"), "我的阅读空间，登录与账号")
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
                        DropdownMenuItem(text = { Text(if (railVisible) "隐藏左侧筛选栏" else "显示左侧筛选栏") },
                            onClick = { tools = false; railOverride = !railVisible; uiPrefs.discoveryRail = railOverride })
                        if (account) DropdownMenuItem(text = { Text("登录与书源设置") },
                            onClick = { tools = false; login = true })
                        DropdownMenuItem(text = { Text("我的阅读空间") }, onClick = { tools = false; onSpace() })
                        DropdownMenuItem(text = { Text("管理与导入书源") }, onClick = { tools = false; onSources() })
                    }
                }
            })
            if (searching && hasSearch) {
                LaunchedEffect(Unit) { searchFocus.requestFocus() }
                OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                    .heightIn(min = 56.dp).focusRequester(searchFocus), singleLine = true,
                    placeholder = { Text("搜索当前书源") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (state.ready && query.isNotBlank()) submit() }),
                    trailingIcon = { IconButton(submit, enabled = query.isNotBlank() && state.ready) {
                        Icon(dev.yingzhou.app.ui.appGlyph("search"), "提交搜索")
                    } })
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
            if (pin) filterStrip()
        }
    }) { padding ->
        Row(Modifier.fillMaxSize().padding(padding)) {
        if (railVisible) DiscoveryRail(filters, active, allowFilter, twoColumns, gridAllowed,
            onFacet = changeFacet, onLayout = { twoColumns = it },
            onFullMenu = { menu = true },
            modifier = Modifier.padding(start = 8.dp, top = 6.dp, bottom = 10.dp))
        LazyVerticalGrid(columns = GridCells.Fixed(if (displayGrid) 2 else 1), state = list,
            modifier = Modifier.weight(1f).fillMaxHeight().imePadding(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 18.dp)) {
            if (!pin) fullRow("filters") { Column { filterStrip() } }
            if (state.keyword.isNotEmpty()) fullRow("keyword") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("“${state.keyword}” 的结果", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(clear) { Text("返回发现") }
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
                    onSearch = { searching = true }, onPick = { picking = true })
            }
            if (sourceFailure) recovery()
            if (actionsOnly && !isResult) fullRow("actions") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 20.dp)) {
                    Text(facet?.title.orEmpty(), style = MaterialTheme.typography.titleMedium)
                    Text("点上方操作，或用 A^Z 选择其他栏目", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
            if (state.books.isNotEmpty()) fullRow("layout") {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("已加载 ${state.books.size} 本", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconToggleButton(checked = !displayGrid, onCheckedChange = { twoColumns = false }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("list"), "列表")
                    }
                    IconToggleButton(checked = displayGrid, enabled = gridAllowed,
                        onCheckedChange = { twoColumns = true }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("grid"), "双列书卡")
                    }
                }
            }
            items(state.books, key = { "book:${it.vodId}" }) { book ->
                val open: () -> Unit = { vm.target(book)?.let(onBook) }
                if (displayGrid) DiscoveryBookCard(book, source?.name.orEmpty(), open)
                else DiscoveryBook(book, source?.name.orEmpty(), open)
            }
            if (showRecovery && !sourceFailure) recovery()
            if (state.books.isNotEmpty() && state.listError.isEmpty()) fullRow("footer") {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    if (state.hasMore) TextButton(vm::more, enabled = state.canAppendDiscovery()) { Text(if (state.loadingMore) "正在加载…" else "加载下一页") }
                    else Text("已经到底了", style = MaterialTheme.typography.labelSmall)
                }
            }
            }
        }
        }
    }
    if (menu && menuItems.isNotEmpty()) DiscoverMenuSheet(menuItems, state.controlValues, state.ready && !state.refreshing, { menu = false }, ::choose,
        { menu = false; vm.refreshMenu() }, state.category)
    if (picking) ReadingSourcePicker(enabled, source?.id, { picking = false }, onSources) { item ->
        query = ""; searching = false; focus.clearFocus(); picking = false; if (item.id != source?.id) onSelect(item)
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
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surface), MaterialTheme.shapes.medium)
        .padding(horizontal = 14.dp, vertical = 8.dp)) {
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
    Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(MaterialTheme.shapes.medium)
        .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surface))
        .clickable(onClick = open).padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        ReadingCover(book.vodPic, book.vodName, Modifier.align(Alignment.CenterHorizontally)
            .widthIn(max = 192.dp).fillMaxWidth().aspectRatio(.75f))
        Text(book.vodName, style = MaterialTheme.typography.titleSmall, minLines = 2, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val info = readingFacts(book, source, remember(book.contentType, book.typeName) { readingFormat(book) })
        if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (book.latest.isNotBlank()) Text("更新 · ${book.latest}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(source, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun DiscoveryBook(book: Vod, source: String, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(MaterialTheme.shapes.medium)
        .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surface))
        .clickable(onClick = open).padding(10.dp)) {
        ReadingCover(book.vodPic, book.vodName, Modifier.width(72.dp).height(96.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(book.vodName, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val format = remember(book.contentType, book.typeName) { readingFormat(book) }
            val info = listOf(format.label, book.typeName).map { it.trim() }
                .filter { it.isNotBlank() }.distinct().joinToString(" · ")
            if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Compat Archive-style tag capsules: word count / status from remarks.
            val tags = (listOf(book.wordCount) + book.vodRemarks.split('·', '/', ' ', '，', ','))
                .map { it.trim() }.filter { it.isNotBlank() && it != book.author && it != book.typeName }
                .distinct().take(5)
            if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                tags.forEach { tag ->
                    Surface(shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f)) {
                        Text(tag, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
            if (book.latest.isNotBlank()) Text("更新 · ${book.latest}", style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (book.vodContent.isNotBlank()) Text(remember(book.vodContent) {
                android.text.Html.fromHtml(book.vodContent.take(1000), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
            }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
