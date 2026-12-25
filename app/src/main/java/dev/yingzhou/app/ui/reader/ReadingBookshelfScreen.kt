package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.reader.bookshelf.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ReadingBookshelfScreen(store: ReadingShelfStore, onExit: () -> Unit, onDiscover: () -> Unit,
    onBook: (ShelfBook) -> Unit, onRead: (ShelfBook) -> Unit, onSearch: () -> Unit = {}) {
    val state by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current.applicationContext
    val uiPrefs = remember(context) { ShelfUiPreferences(context) }
    var group by rememberSaveable { mutableStateOf(uiPrefs.group.ifBlank { "全部" }) }
    var tag by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var grid by rememberSaveable { mutableStateOf(uiPrefs.grid) }
    var sort by rememberSaveable { mutableIntStateOf(uiPrefs.sort.ordinal) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var menu by remember { mutableStateOf(false) }
    var groups by remember { mutableStateOf(false) }
    var newGroup by remember { mutableStateOf("") }
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var moving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var sync by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val gridState = rememberLazyGridState()
    fun run(block: suspend () -> Unit) { if (!busy) scope.launch {
        busy = true
        try { block() } catch (e: Exception) { message = e.message ?: "书架操作失败，请重试" }
        finally { busy = false }
    } }
    val localImporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) run {
            var added = 0; val failures = mutableListOf<String>()
            for (uri in uris.take(50)) {
                try {
                    val book = dev.yingzhou.app.reader.local.LocalBookStore.import(context, uri)
                    store.add(dev.yingzhou.app.reader.local.LocalBookStore.shelfResult(book), "本地")
                    added++
                } catch (e: Exception) { failures += e.message ?: "导入失败" }
            }
            message = "本地书导入完成：$added 本入架" +
                if (failures.isEmpty()) "" else "；${failures.size} 个失败：${failures.first()}"
        }
    }

    // 布局/排序/分组跨重启保留；分组被删或标签消失时回退，不留失效筛选。
    LaunchedEffect(grid) { uiPrefs.grid = grid }
    LaunchedEffect(sort) { uiPrefs.sort = ShelfSort.entries[sort.coerceIn(0, 2)] }
    LaunchedEffect(group) { uiPrefs.group = if (group == "全部") "" else group }
    LaunchedEffect(state.loaded, state.groups) {
        if (state.loaded && group != "全部" && group !in state.groups) group = "全部"
    }
    val tags = remember(state.books) { ReadingShelfRules.shelfTags(state.books) }
    LaunchedEffect(tags) { if (tag.isNotBlank() && tags.none { it.first.equals(tag, ignoreCase = true) }) tag = "" }
    // 输入不变就不重算：此前每次重组（选中态、菜单开合）都全量过滤+排序。
    // 过滤口径统一走纯规则：分组+标签+关键词（书名/作者/书源/分类/章节）。
    val books = remember(state.books, group, tag, query, sort) {
        ReadingShelfRules.select(state.books, query = query,
            group = group.takeIf { it != "全部" }, tag = tag.takeIf { it.isNotBlank() },
            sort = ShelfSort.entries[sort.coerceIn(0, 2)])
    }
    val contentState = shelfContentState(state.loaded, books.isNotEmpty(), state.books.isNotEmpty(),
        query.isNotBlank() || tag.isNotBlank(), group != "全部", state.error.contains("原文件已保留"))
    LaunchedEffect(books) { selected = selected.intersect(books.map { it.key }.toSet()) }
    BackHandler(enabled = managing || query.isNotBlank() || tag.isNotBlank()) {
        when {
            managing -> { managing = false; selected = emptySet() }
            query.isNotBlank() -> query = ""
            else -> tag = ""
        }
    }
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = { TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent), title = { Text(if (managing) "已选 ${selected.size} 本" else "书架", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
        navigationIcon = { if (managing) IconButton(onClick = { managing = false; selected = emptySet() }) {
            Icon(dev.yingzhou.app.ui.appGlyph("close"), "退出管理")
        } }, actions = {
            // 顶栏只留全局搜索 + 更多：同步/布局/排序/分组收进菜单，避免四钮挤占且与菜单重复。
            val searchInteraction = remember { MutableInteractionSource() }
            IconButton(onClick = onSearch, interactionSource = searchInteraction,
                modifier = Modifier.size(48.dp).yzPressScale(searchInteraction, .9f)) { ReaderIconTile("search", "搜索书籍", sizeDp = 36) }
            val menuInteraction = remember { MutableInteractionSource() }
            IconButton(onClick = { menu = true }, interactionSource = menuInteraction,
                modifier = Modifier.size(48.dp).yzPressScale(menuInteraction, .9f)) { ReaderIconTile("more", "书架更多", sizeDp = 36) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (grid) "切换列表" else "切换封面网格") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph(if (grid) "list" else "grid"), null)
                }, onClick = { grid = !grid; menu = false })
                DropdownMenuItem(text = { Text("排序：${listOf("最近阅读", "加入时间", "书名")[sort]}") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("sort"), null)
                }, onClick = { sort = (sort + 1) % 3; menu = false })
                DropdownMenuItem(text = { Text(if (managing) "完成管理" else "书架管理") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), null)
                }, onClick = { managing = !managing; selected = emptySet(); menu = false })
                DropdownMenuItem(text = { Text("分组管理") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("folder"), null)
                }, onClick = { groups = true; menu = false })
                DropdownMenuItem(text = { Text("检查书架更新") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("cloud-sync"), null)
                }, enabled = !busy && state.books.isNotEmpty(), onClick = {
                    menu = false
                    run {
                        // 并发 3、单本 30s：详情新数据与在架基线比，首检只建基线。
                        val targets = state.books.filter {
                            it.origin.kind != dev.yingzhou.app.reader.local.LocalBookStore.KIND &&
                                it.vod.vodId.isNotBlank()
                        }
                        val skipped = state.books.size - targets.size
                        val fresh = java.util.Collections.synchronizedMap(
                            mutableMapOf<String, dev.yingzhou.app.data.Vod>())
                        var failed = 0
                        val gate = kotlinx.coroutines.sync.Semaphore(3)
                        kotlinx.coroutines.coroutineScope {
                            targets.forEach { book -> launch {
                                gate.acquire()
                                try {
                                    val resolver = dev.yingzhou.app.ui.player
                                        .RecommendationResolver(book.origin)
                                    try {
                                        kotlinx.coroutines.withTimeoutOrNull(30_000) {
                                            resolver.detail(book.vod.vodId)
                                        }?.let { fresh[book.key] = it }
                                            ?: synchronized(fresh) { failed++ }
                                    } finally { runCatching { resolver.close() } }
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                catch (_: Exception) { synchronized(fresh) { failed++ } }
                                finally { gate.release() }
                            } }
                        }
                        val updated = if (fresh.isEmpty()) 0 else store.applyUpdateCheck(fresh)
                        message = "更新检查完成：查了 ${fresh.size} 本，$updated 本有更新" +
                            (if (failed > 0) "，$failed 本没查到（源站无响应或详情不一致）" else "") +
                            (if (skipped > 0) "，跳过 $skipped 本本地书" else "")
                    }
                })
                DropdownMenuItem(text = { Text("导入本地书 TXT/EPUB") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("folder"), null)
                }, onClick = {
                    menu = false
                    runCatching { localImporter.launch(arrayOf("*/*")) }
                        .onFailure { message = "没有可用的文件选择器" }
                })
                DropdownMenuItem(text = { Text("粘贴网址加书") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("link"), null)
                }, onClick = { menu = false; onSearch() })
                DropdownMenuItem(text = { Text("阅读备份与恢复") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("cloud-sync"), null)
                }, onClick = { sync = true; menu = false })
                DropdownMenuItem(text = { Text("去发现找书") }, leadingIcon = {
                    Icon(dev.yingzhou.app.ui.appGlyph("compass"), null)
                }, onClick = { menu = false; onDiscover() })
            }
        }) }, bottomBar = {
        if (managing) Surface(tonalElevation = 2.dp) { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(modifier = Modifier.heightIn(min = 48.dp), onClick = { selected = if (books.isNotEmpty() && books.all { it.key in selected }) emptySet() else books.map { it.key }.toSet() }) { Text("全选") }
            TextButton(onClick = { moving = true }, enabled = selected.isNotEmpty() && !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("移组") }
            val allPinned = selected.isNotEmpty() &&
                state.books.filter { it.key in selected }.all { it.pinned }
            TextButton(onClick = { run { store.setPinned(selected, !allPinned); managing = false; selected = emptySet() } },
                enabled = selected.isNotEmpty() && !busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(if (allPinned) "取消置顶" else "置顶") }
            TextButton(onClick = { deleting = true }, enabled = selected.isNotEmpty() && !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text("移出", color = MaterialTheme.colorScheme.error) }
        } }
    }) { padding -> Column(Modifier.fillMaxSize().padding(padding)) {
        if (dev.yingzhou.app.ui.rememberIsOffline()) {
            dev.yingzhou.app.ui.YzOfflineBanner(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), singleLine = true, shape = RoundedCornerShape(12.dp),
            placeholder = { Text("按书名、作者、书源或标签筛选") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("filter"), null) }, trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "清空搜索") }
            }, colors = yzOutlinedTextFieldColors())
        val groupCounts = remember(state.books) { state.books.groupingBy { it.group }.eachCount() }
        val groupLabels = remember(state.groups) { (listOf("全部") + state.groups).distinct() }
        val groupRowState = rememberLazyListState()
        LazyRow(state = groupRowState, flingBehavior = rememberSnapFlingBehavior(groupRowState),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groupLabels, key = { it }) { label ->
                val count = if (label == "全部") state.books.size else groupCounts[label] ?: 0
                ReaderChoiceChip("$label · $count", selected = group == label,
                    onClick = { group = label })
            }
        }
        // 标签筛选：来自在架书的分类，点选与分组/关键词叠加，再点取消。
        val tagRowState = rememberLazyListState()
        if (tags.isNotEmpty()) LazyRow(state = tagRowState,
            flingBehavior = rememberSnapFlingBehavior(tagRowState),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tags, key = { it.first }) { (name, count) ->
                ReaderChoiceChip("$name · $count", selected = tag == name,
                    onClick = { tag = if (tag == name) "" else name })
            }
        }
        // 继续阅读大卡（微信读书式层级）：最近读过的一本置顶，点开直接续读；
        // 筛选/管理时不显示，避免与结果列表抢位。
        val continueBook = remember(state.books) {
            dev.yingzhou.app.reader.continueReadingCandidate(state.books) { it.lastReadAt }
        }
        if (continueBook != null && query.isBlank() && tag.isBlank() && !managing && group == "全部") {
            Surface(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(ReaderHierarchy.CARD_RADIUS_DP.dp))
                    .combinedClickable(onClick = { onRead(continueBook) },
                        onLongClick = { onBook(continueBook) }),
                shape = RoundedCornerShape(ReaderHierarchy.CARD_RADIUS_DP.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f),
            ) {
                Row(Modifier.padding(ReaderHierarchy.CARD_PADDING_DP.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    ReadingCover(continueBook.vod.vodPic, continueBook.vod.vodName,
                        Modifier.width(56.dp).height(76.dp), continueBook.vod.vodPicHeaders)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("继续阅读", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold)
                        Text(continueBook.vod.vodName,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = ReaderHierarchy.HERO_TITLE_SP.sp,
                                lineHeight = ReaderHierarchy.HERO_TITLE_LINE_SP.sp),
                            fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(continueBook.chapterName.ifBlank { "尚未开始阅读" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // 真实进度：已知总章数才画条+百分比，未知只给来源/分组。
                        val progress = ReaderZoneUpgrade.readingProgress(
                            continueBook.chapterIndex, continueBook.knownChapters)
                        if (progress != null) {
                            LinearProgressIndicator(progress = { progress },
                                Modifier.fillMaxWidth().height(4.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .14f))
                            Text(ReaderZoneUpgrade.progressLabel(
                                continueBook.chapterIndex, continueBook.knownChapters),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${continueBook.sourceName.ifBlank { "原书源" }} · ${continueBook.group}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    // 主行动座：暖金圆座+线性播放图标，与全区20dp图标同规格。
                    Surface(shape = androidx.compose.foundation.shape.CircleShape,
                        color = MaterialTheme.colorScheme.primary) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Icon(dev.yingzhou.app.ui.appGlyph("play"), "继续阅读",
                                Modifier.size(ReaderZoneUpgrade.ICON_DP.dp),
                                tint = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }
        if (busy || !state.loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.error.isNotBlank() && contentState != ShelfContentState.INITIAL_ERROR) {
            Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = RoundedCornerShape(12.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(state.error, Modifier.weight(1f).padding(vertical = 12.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { store.reload() }) { Text("重试") }
                }
            }
        }
        when (contentState) {
            ShelfContentState.LOADING -> ShelfStatusPanel(Modifier.weight(1f),
                icon = { CircularProgressIndicator() }, title = "正在加载书架…",
                detail = "读取完成前不会显示空书架。")
            ShelfContentState.INITIAL_ERROR -> ShelfStatusPanel(Modifier.weight(1f),
                icon = { Icon(dev.yingzhou.app.ui.appGlyph("alert"), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.error) },
                title = "书架暂时无法读取", detail = state.error,
                action = { TextButton(onClick = { store.reload() }) { Text("重新读取") } })
            ShelfContentState.SEARCH_EMPTY -> ShelfStatusPanel(Modifier.weight(1f),
                icon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                title = "没有匹配的书籍",
                detail = when {
                    query.isNotBlank() && tag.isNotBlank() -> "“$tag”标签下未找到“$query”。"
                    tag.isNotBlank() -> "当前分组里没有“$tag”标签的书。"
                    else -> "书名、作者或书源中未找到“$query”。"
                },
                action = { TextButton(onClick = { query = ""; tag = "" }) { Text("清除筛选") } })
            ShelfContentState.GROUP_EMPTY -> ShelfStatusPanel(Modifier.weight(1f),
                icon = { Icon(dev.yingzhou.app.ui.appGlyph("book"), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                title = "“$group”分组还没有书", detail = "书架其他分组中的书籍与阅读进度仍保留。",
                action = { TextButton(onClick = { group = "全部" }) { Text("查看全部") } })
            ShelfContentState.EMPTY -> ShelfStatusPanel(Modifier.weight(1f),
                icon = { Icon(dev.yingzhou.app.ui.appGlyph("book"), null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                title = "书架还空着", detail = "从发现选择书籍，加入书架后可在这里继续阅读。",
                action = { TextButton(onClick = onDiscover) { Text("去发现") } })
            ShelfContentState.CONTENT -> if (grid) {
                val fontScale = LocalDensity.current.fontScale
                LazyVerticalGrid(GridCells.Adaptive(minSize = shelfGridMinCellDp(fontScale).dp),
                    Modifier.weight(1f), state = gridState, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(books, key = { _, it -> it.key }, contentType = { _, _ -> "book" }) { index, book ->
                        Column(Modifier.animateItem().readerEnterStagger(index)) {
                            val cardInteraction = remember { MutableInteractionSource() }
                            Box(Modifier.fillMaxWidth().yzPressScale(cardInteraction, .97f)
                                .combinedClickable(interactionSource = cardInteraction, indication = null,
                                onClick = { if (managing) selected = if (book.key in selected) selected - book.key else selected + book.key else onRead(book) },
                                onLongClick = { onBook(book) })) {
                                Surface(shape = RoundedCornerShape(14.dp), border = if (book.key in selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))) {
                                    ReadingCover(book.vod.vodPic, book.vod.vodName, Modifier.fillMaxWidth().aspectRatio(.75f), book.vod.vodPicHeaders)
                                }
                                if (managing) Checkbox(book.key in selected, { selected = if (it) selected + book.key else selected - book.key },
                                    Modifier.align(Alignment.TopEnd))
                                else Surface(Modifier.align(Alignment.BottomEnd).padding(4.dp), shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = .92f)) {
                                    IconButton(onClick = { onBook(book) }, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                                        Icon(dev.yingzhou.app.ui.appGlyph("more"), "${book.vod.vodName}书籍操作")
                                    }
                                }
                            }
                            val badges = ReaderZoneUpgrade.shelfBadges(book.hasUpdate, book.pinned)
                            if (badges.isNotEmpty()) Row(Modifier.padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                badges.forEach { badge ->
                                    Surface(shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = .14f),
                                        border = BorderStroke(1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = .55f))) {
                                        Text(badge, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                            }
                            Text(book.vod.vodName, Modifier.padding(top = if (badges.isEmpty()) 8.dp else 4.dp),
                                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(if (book.hasUpdate && book.vod.latest.isNotBlank()) "最新 · ${book.vod.latest}" else book.chapterName.ifBlank { "尚未开始阅读" }, Modifier.padding(top = 2.dp),
                                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("${book.sourceName.ifBlank { "原书源" }} · ${book.group}",
                                Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                // 横屏/宽屏列表双列（大字体回单列）；封面网格模式仍自适应多列。
                val listColumns = readerShelfListColumns(
                    LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
                val toggleBook: (ShelfBook) -> Unit = { book ->
                    selected = if (book.key in selected) selected - book.key else selected + book.key
                }
                if (listColumns == 2) {
                    LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), state = gridState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(books, key = { it.key }, contentType = { "book" }) { book ->
                            ShelfBookRow(book, managing, book.key in selected, compact = true,
                                onToggle = { toggleBook(book) },
                                onRead = { onRead(book) }, onBook = { onBook(book) })
                        }
                    }
                } else LazyColumn(Modifier.weight(1f), state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
                    items(books, key = { it.key }, contentType = { "book" }) { book ->
                        ShelfBookRow(book, managing, book.key in selected, compact = false,
                            onToggle = { toggleBook(book) },
                            onRead = { onRead(book) }, onBook = { onBook(book) })
                        Spacer(Modifier.height(2.dp))
                    }
                }
            }
        }
    } }
    if (sync) ReadingSyncDialog { sync = false }
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    if (deleting) AlertDialog(onDismissRequest = { if (!busy || busyEscape) deleting = false }, title = { Text("移出 ${selected.size} 本书？") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("只移出书架，原书源和正文阅读进度保留。本地书会同时删除导入的文件副本。")
            if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
        } }, confirmButton = { TextButton(enabled = !busy, onClick = {
            run {
                val localIds = state.books.filter { it.key in selected &&
                    it.origin.kind == dev.yingzhou.app.reader.local.LocalBookStore.KIND }
                    .map { dev.yingzhou.app.reader.local.LocalBookStore.bookIdOf(it.origin.sourceId) }
                store.remove(selected)
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    localIds.forEach { dev.yingzhou.app.reader.local.LocalBookStore.delete(context, it) }
                }
                selected = emptySet(); deleting = false; managing = false }
        }) { Text("移出书架") } }, dismissButton = { TextButton(onClick = { deleting = false }) { Text("取消") } })
    if (moving) AlertDialog(onDismissRequest = { moving = false }, title = { Text("移动到分组") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ReaderSectionHeader("目标分组", "已选 ${selected.size} 本，点分组即移动")
            state.groups.forEach { name ->
                ReaderChoiceRow(name, selected = group == name,
                    subtitle = if (group == name) "当前筛选分组" else "",
                    onClick = { run { store.move(selected, name); selected = emptySet(); moving = false; managing = false } })
            }
            if (state.groups.isEmpty()) ReaderEmptyState("还没有分组", "先在分组管理里新建分组，再回来移动。")
        }
    }, confirmButton = { TextButton(onClick = { moving = false }) { Text("关闭") } })
    if (groups) AlertDialog(onDismissRequest = { groups = false; renaming = null }, title = { Text("分组管理") }, text = { Column {
        OutlinedTextField(newGroup, { newGroup = it.take(40) }, label = { Text("新分组名称") }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
        state.groups.forEach { name ->
            if (renaming == name) Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(renameText, { renameText = it.take(40) }, Modifier.weight(1f),
                    label = { Text("重命名「$name」") }, singleLine = true, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                TextButton(enabled = renameText.isNotBlank() && !busy, onClick = {
                    val target = renameText.trim()
                    run { store.renameGroup(name, target); if (group == name) group = target; renaming = null }
                }) { Text("保存") }
                TextButton(onClick = { renaming = null }) { Text("取消") }
            } else Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f))
                if (name != "默认") {
                    TextButton(onClick = { renaming = name; renameText = name }) { Text("重命名") }
                    TextButton(onClick = { run { store.deleteGroup(name); if (group == name) group = "全部" } }) { Text("解散") }
                }
            }
        }
    } }, confirmButton = { TextButton(enabled = newGroup.isNotBlank() && !busy, onClick = { run { store.createGroup(newGroup); newGroup = "" } }) { Text("创建") } },
        dismissButton = { TextButton(onClick = { groups = false; renaming = null }) { Text("完成") } })
    if (message.isNotBlank()) AlertDialog(onDismissRequest = { message = "" }, text = { Text(message) }, confirmButton = { TextButton(onClick = { message = "" }) { Text("确定") } })
}

/** 书架列表行（单列/横屏双列共用，回调不变）：管理勾选、点读、长按详情、更多 ≥48dp。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ShelfBookRow(book: ShelfBook, managing: Boolean, checked: Boolean, compact: Boolean,
    onToggle: () -> Unit, onRead: () -> Unit, onBook: () -> Unit) {
    val rowInteraction = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).yzPressScale(rowInteraction, .985f)
        .combinedClickable(interactionSource = rowInteraction, indication = null,
            onClick = { if (managing) onToggle() else onRead() },
            onLongClick = onBook).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (managing) Checkbox(checked, { onToggle() },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp))
        ReadingCover(book.vod.vodPic, book.vod.vodName,
            Modifier.width(if (compact) 52.dp else 64.dp)
                .height(if (compact) 70.dp else 86.dp), book.vod.vodPicHeaders)
        Column(Modifier.weight(1f).padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val badges = ReaderZoneUpgrade.shelfBadges(book.hasUpdate, book.pinned)
            if (badges.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                badges.forEach { badge ->
                    Surface(shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = .14f),
                        border = BorderStroke(1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = .55f))) {
                        Text(badge, Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            Text(book.vod.vodName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis)
            Text(book.chapterName.ifBlank { "尚未开始阅读" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${book.sourceName.ifBlank { "原书源" }} · ${book.group}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (!managing) IconButton(onClick = onBook,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("more"), "${book.vod.vodName}书籍操作")
        }
    }
}

@Composable
private fun ShelfStatusPanel(modifier: Modifier, icon: @Composable () -> Unit, title: String, detail: String,
    action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        icon()
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(detail, Modifier.padding(top = 8.dp, bottom = 16.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        action?.invoke()
    }
}

@Composable
internal fun ReadingCover(url: String, name: String, modifier: Modifier = Modifier, headers: String = "") {
    Surface(modifier.clip(RoundedCornerShape(ReaderZoneUpgrade.COVER_RADIUS_DP.dp)), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(contentAlignment = Alignment.Center) {
            Text(name.take(8), Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis)
            // 负缓存退避期内的坏封面不发请求、只显占位（滚动回来不再重复
            // 打坏图床）；退避过期后下次组合自动重试，成功即清计数。
            val negative = dev.yingzhou.app.reader.CoverNegativeCaches.shared
            var suppressed by remember(url, headers) {
                mutableStateOf(negative.isSuppressed(url, headers))
            }
            if (url.isNotBlank() && !suppressed) {
                val context = LocalContext.current
                // One automatic retry with Referer dropped + cache reads bypassed:
                // covers hosts that reject the source Referer. The interceptor
                // already retries anti-hotlink status codes inside attempt 0.
                // 两次都失败才进负缓存退避。
                var attempt by remember(url, headers) { mutableIntStateOf(0) }
                val model = remember(context, url, headers, attempt) {
                    dev.yingzhou.app.ui.imaging.CoverUrl.request(context, url, headers, attempt,
                        onError = {
                            if (attempt == 0) attempt = 1
                            else { negative.recordFailure(url, headers); suppressed = true }
                        },
                        onSuccess = { negative.recordSuccess(url, headers) })
                }
                AsyncImage(model = model, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
