package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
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
    val selections: Map<String, String>)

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
    onExit: () -> Unit, onSources: () -> Unit, onSelect: (SearchSource) -> Unit, onBook: (SourceSearchResult) -> Unit) {
    val state by vm.state.collectAsState()
    val source = state.selected
    val enabled = remember(state.sources, settings) { settings.enabledSources(state.sources) }
    val sections = remember(state.discover) { discoverSections(state.discover) }
    val controls = remember(state.discover) { state.discover.filter { !it.heading && it.type in setOf("select", "toggle", "text", "password", "button") } }
    val surface = pageAppearanceColor(true, MaterialTheme.colorScheme.surface)
    val rememberedGroups = remember(source?.id) { mutableMapOf<Int, String>() }
    var picking by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable(source?.id, state.keyword) { mutableStateOf(state.keyword) }
    var sectionIndex by rememberSaveable(source?.id) { mutableIntStateOf(0) }
    LaunchedEffect(state.category, sections) {
        sections.indexOfFirst { group -> group.items.any { it.id == state.category } }.takeIf { it >= 0 }?.let { sectionIndex = it
            sections[it].items.firstOrNull { entry -> entry.id == state.category }?.let { entry -> rememberedGroups[it] = entry.url }
        }
    }
    val section = sections.getOrNull(sectionIndex) ?: sections.firstOrNull()
    val focus = LocalFocusManager.current
    val busy = state.refreshing || state.loading || state.loadingMore
    val submit = { focus.clearFocus(); vm.search(query) }
    val clear = { query = ""; vm.clearSearch() }
    val revision by ReadingActions.revision.collectAsState()
    var observedRevision by remember { mutableLongStateOf(revision) }
    LaunchedEffect(revision) {
        if (revision != observedRevision) {
            observedRevision = revision
            if (source != null && source.id == ReadingActions.changedSource) vm.refreshMenu()
        }
    }
    // Empty loading layouts must never clamp or overwrite a saved book position.
    val positionKey = remember(source?.id, state.keyword, state.category, state.selections) {
        DiscoveryPositionKey(source?.id.orEmpty(), state.keyword, state.category, state.selections.toMap())
    }
    val hasResults = state.books.isNotEmpty()
    var twoColumns by rememberSaveable { mutableStateOf(DiscoveryScreenMemory.twoColumns) }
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
    if (state.hasMore && !busy && state.error.isEmpty()) LaunchedEffect(list, source?.id, state.category, state.keyword, state.page) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == "footer" } }.first { it }; vm.more()
    }
    fun choose(item: DiscoverItem, value: String?) {
        if (item.url.isNotBlank() && (item.action.isBlank() || item.type in setOf("", "url"))) { menu = false; vm.category(item.id) }
        else vm.discoverAction(item, value)
    }
    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent), title = {
            Row(Modifier.clickable { picking = true }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(source?.name ?: "选择发现书源", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(dev.yingzhou.app.ui.appGlyph("expand"), "选择书源", Modifier.size(20.dp))
            }
        }, actions = {
            if (source?.searchable == true) IconButton({ searchOpen = !searchOpen }) { Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索当前书源") }
            IconButton({ menu = true }, enabled = state.discover.isNotEmpty() || state.classes.isNotEmpty()) { Icon(dev.yingzhou.app.ui.appGlyph("settings"), "完整发现菜单") }
            IconButton({ login = true }, enabled = state.hasLogin) { Icon(dev.yingzhou.app.ui.appGlyph("user"), "账号与书源设置") }
            if (busy) IconButton(vm::cancelLoading) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "取消加载") }
            else IconButton(vm::retry) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新书目") }
        })
    }) { padding ->
        LazyVerticalGrid(columns = GridCells.Fixed(if (twoColumns) 2 else 1), state = list,
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 18.dp)) {
            if (searchOpen || state.keyword.isNotEmpty()) fullRow("search") {
                OutlinedTextField(query, { query = it.take(200) }, Modifier.fillMaxWidth().padding(vertical = 6.dp), singleLine = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                    placeholder = { Text("搜索书名 / 作者 · 当前书源") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (state.ready) submit() }), trailingIcon = { Row {
                        if (query.isNotEmpty() || state.keyword.isNotEmpty()) IconButton(clear) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "清除搜索") }
                        IconButton(submit, enabled = query.isNotBlank() && state.ready) { Icon(dev.yingzhou.app.ui.appGlyph("search"), "搜索") }
                    } })
            }
            if (state.keyword.isNotEmpty()) fullRow("keyword") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("“${state.keyword}” 的结果", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(clear) { Text("返回发现") }
                }
            } else {
                if (controls.isNotEmpty() || sections.size > 1) fullRow("controls") {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiscoverScenePicker(sections, sectionIndex, !busy) { index ->
                            if (index != sectionIndex) {
                                sectionIndex = index
                                val group = sections[index]
                                (group.items.firstOrNull { it.url == rememberedGroups[index] } ?: group.items.firstOrNull())?.let { choose(it, null) }
                            }
                        }
                        DiscoverFilterRows(controls, state.controlValues, !busy, ::choose)
                    }
                }
                val entries = section?.items.orEmpty().ifEmpty {
                    state.classes.map { DiscoverItem(it.typeId, it.typeName, url = it.typeId) }
                }
                if (entries.isNotEmpty()) fullRow("categories") {
                    val tags = rememberLazyListState()
                    LaunchedEffect(state.category, entries) {
                        entries.indexOfFirst { it.id == state.category }.takeIf { it >= 0 }?.let { tags.scrollToItem(it) }
                    }
                    LazyRow(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        state = tags, horizontalArrangement = Arrangement.spacedBy(3.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                        items(entries, key = { it.id }) { item ->
                            TextButton(onClick = { choose(item, null) }, colors = ButtonDefaults.textButtonColors(
                                containerColor = if (state.category == item.id) MaterialTheme.colorScheme.primaryContainer.copy(alpha = .65f) else Color.Transparent),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(item.label, Modifier.widthIn(max = 138.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (state.category == item.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                if (state.filters.isNotEmpty()) fullRow("sourceFilters") {
                    dev.yingzhou.app.ui.home.VideoFilterPanel(state.filters, state.selections, vm::filter, vm::clearFilters)
                }
            }
            if (state.loading || state.refreshing) fullRow("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val sourceFailure = state.menuError.isNotBlank() || state.catalogError.isNotBlank()
            val showRecovery = sourceFailure || state.error.isNotBlank() || (!busy && state.books.isEmpty())
            // Keep source errors above existing results, and append failures at the pagination cursor.
            fun recovery() = fullRow("recovery") {
                DiscoveryRecovery(state, enabled.isEmpty(), busy, onSources,
                    retry = vm::retry, refreshCatalog = { vm.refreshSources() },
                    onCategory = { id ->
                        focus.clearFocus()
                        query = ""
                        searchOpen = false
                        vm.category(id)
                    },
                    onMenu = { menu = true }, onLogin = { login = true },
                    onSearch = { searchOpen = true }, onPick = { picking = true })
            }
            if (sourceFailure) recovery()
            fullRow("layout") {
                Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("已加载 ${state.books.size} 本", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    IconToggleButton(checked = !twoColumns, onCheckedChange = { twoColumns = false }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("list"), "列表")
                    }
                    IconToggleButton(checked = twoColumns, onCheckedChange = { twoColumns = true }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("grid"), "双列书卡")
                    }
                }
            }
            items(state.books, key = { "book:${it.vodId}" }) { book ->
                val open: () -> Unit = { vm.target(book)?.let(onBook) }
                if (twoColumns) DiscoveryBookCard(book, source?.name.orEmpty(), open)
                else DiscoveryBook(book, source?.name.orEmpty(), open)
            }
            if (showRecovery && !sourceFailure) recovery()
            if (state.books.isNotEmpty() && state.error.isEmpty()) fullRow("footer") {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    if (state.hasMore) TextButton(vm::more, enabled = !state.loadingMore) { Text(if (state.loadingMore) "正在加载…" else "加载下一页") }
                    else Text("已经到底了", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    val menuItems = state.discover.ifEmpty { state.classes.map { DiscoverItem(it.typeId, it.typeName, it.typeId) } }
    if (menu && menuItems.isNotEmpty()) DiscoverMenuSheet(menuItems, state.controlValues, !busy, { menu = false }, ::choose,
        { menu = false; vm.refreshMenu() }, state.category)
    if (picking) ReadingSourcePicker(enabled, source?.id, { picking = false }, onSources) { item ->
        query = ""; focus.clearFocus(); onSelect(item); picking = false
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
    val problem = state.menuError.ifBlank { state.error }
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
            RecoveryMessage(problem + "\n（映舟 " + dev.yingzhou.app.BuildConfig.VERSION_NAME + "）", true, busy, retry)
        } else if (state.catalogError.isBlank()) {
            val message = when {
                noSources -> "导入书源，开始发现"
                state.keyword.isNotBlank() -> "当前书源没有匹配结果"
                available -> "当前栏目暂无书目"
                else -> "当前书源没有提供分类"
            }
            RecoveryMessage(message, false, busy, retry)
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
        val info = listOf(book.author, book.typeName, book.vodRemarks, book.latest)
            .filter { it.isNotBlank() && it != source }.distinct().joinToString(" · ")
        Text(info, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Archive-style tag capsules: word count / status / rating / genre from remarks+kind.
            val tags = (listOf(book.wordCount, book.typeName) + book.vodRemarks.split('·', '/', ' ', '，', ','))
                .map { it.trim() }.filter { it.isNotBlank() && it != book.author }.distinct().take(5)
            if (tags.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                tags.forEach { tag ->
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f)) {
                        Text(tag, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
            if (book.latest.isNotBlank()) Text(book.latest, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (book.vodContent.isNotBlank()) Text(remember(book.vodContent) {
                android.text.Html.fromHtml(book.vodContent.take(1000), android.text.Html.FROM_HTML_MODE_LEGACY).toString().trim()
            }, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
