package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzChip

import dev.yingzhou.app.ui.YzSwitch

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LocalSource
import dev.yingzhou.app.data.LocalSourceDraft
import dev.yingzhou.app.reader.ReadingSourcePreferences
import dev.yingzhou.app.reader.legado.BookRules
import dev.yingzhou.app.reader.legado.ImportRecord
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.SourceEditModel
import dev.yingzhou.app.reader.legado.SourceSortKey
import dev.yingzhou.app.reader.legado.SourceSortMode
import dev.yingzhou.app.reader.legado.SourceStatusFilter
import dev.yingzhou.app.reader.legado.defaultAscending
import dev.yingzhou.app.reader.legado.dragTargetIndex
import dev.yingzhou.app.reader.legado.editGroups
import dev.yingzhou.app.reader.legado.moved
import dev.yingzhou.app.reader.legado.parseGroups
import dev.yingzhou.app.reader.legado.pinToEdge
import dev.yingzhou.app.reader.legado.sortedByMode
import dev.yingzhou.app.reader.legado.sourceGroupCounts
import dev.yingzhou.app.reader.legado.sourceMatches
import dev.yingzhou.app.subscription.TvBoxJson
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

/**
 * Book-source manager: group/status filters, batch enable/disable/export/
 * delete, drag reorder, and per-source edit/test/login/copy/share actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingSourcesScreen(vm: ReadingHubViewModel, preferences: ReadingSourcePreferences,
    onExit: () -> Unit, onInterfaces: () -> Unit, onDiscover: (SearchSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsState()
    val settings by preferences.state.collectAsState()
    val local by AppGraph.content.local.state.collectAsState()
    val revision by LegadoStore.revision.collectAsState()
    var records by remember { mutableStateOf<Map<String, ImportRecord>>(emptyMap()) }
    var query by rememberSaveable { mutableStateOf("") }
    var groupFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var statusFilter by rememberSaveable { mutableStateOf(SourceStatusFilter.ALL) }
    var message by remember { mutableStateOf("") }
    var validateNotes by remember { mutableStateOf<Map<String,String>>(emptyMap()) }
    var sorting by remember { mutableStateOf(false) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var busy by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Pair<SearchSource, String>?>(null) }
    var renaming by remember { mutableStateOf<SearchSource?>(null) }
    var loginFor by remember { mutableStateOf<SearchSource?>(null) }
    var deleting by remember { mutableStateOf<List<SearchSource>>(emptyList()) }
    var exportIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var exportNote by rememberSaveable { mutableStateOf("") }
    var sortModeName by rememberSaveable { mutableStateOf(SourceSortMode.MANUAL.name) }
    var sortAscending by rememberSaveable { mutableStateOf(true) }
    var sortDialog by remember { mutableStateOf(false) }
    var groupDialog by remember { mutableStateOf(false) }
    var debugFor by remember { mutableStateOf<SearchSource?>(null) }
    // 批量校验：结果持久化，重启后行内仍显示上次校验结论。
    val checkStore = remember(context) { dev.yingzhou.app.reader.legado.SourceCheckStore(context) }
    var checkResults by remember { mutableStateOf<Map<String, dev.yingzhou.app.reader.legado.SourceBatchCheck.Result>>(emptyMap()) }
    var batchDialog by remember { mutableStateOf(false) }
    var batchRunning by remember { mutableStateOf(false) }
    var batchProgress by remember { mutableStateOf<dev.yingzhou.app.reader.legado.SourceBatchCheck.Progress?>(null) }
    var batchJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val batchEscape = dev.yingzhou.app.ui.rememberBusyEscape(batchRunning)
    var onlyFailed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        checkResults = withContext(Dispatchers.IO) { checkStore.load() }
        validateNotes = checkResults.mapValues { (_, r) ->
            dev.yingzhou.app.reader.validateSubtitle(r.ok, r.summary + " · ${r.respondMs}ms")
        }
    }
    val sortMode = SourceSortMode.entries.firstOrNull { it.name == sortModeName }
        ?: SourceSortMode.MANUAL

    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message?.take(300) ?: "书源操作失败，请重试" }
            finally { busy = false }
        }
    }
    LaunchedEffect(revision) {
        try { records = LegadoStore.records() }
        catch (e: java.io.IOException) { message = e.message.orEmpty() }
    }
    val all = remember(state.sources, settings.order) {
        val order = settings.order.withIndex().associate { it.value to it.index }
        state.sources.sortedBy { order[it.id] ?: Int.MAX_VALUE }
    }
    // Drag reorder works on a draft order, persisted when the drag ends.
    var draftOrder by remember { mutableStateOf<List<String>?>(null) }
    val ordered = remember(all, draftOrder) {
        val draft = draftOrder ?: return@remember all
        val rank = draft.withIndex().associate { it.value to it.index }
        all.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }
    fun groupOf(row: SearchSource) = records[row.id]?.group ?: row.groupName
    fun hasLogin(row: SearchSource) = records[row.id]?.hasLogin == true
    // 有效启用 = JSON enabled 声明 && prefs 未停用（双轨统一后两者一致，此处双保险）。
    fun effectiveEnabled(row: SearchSource) =
        (records[row.id]?.enabled ?: true) && row.id !in settings.disabled
    suspend fun applyEnabled(rows: List<SearchSource>, turnOn: Boolean) {
        val legado = rows.filter { it.snapshot.kind == "LEGADO" }.map { it.id }
        if (legado.isNotEmpty()) LegadoStore.setEnabled(legado, turnOn)
        preferences.setEnabled(rows.map { it.id }, turnOn)
        if (legado.isNotEmpty()) vm.refreshSources()
    }
    val shown = remember(ordered, query, groupFilter, statusFilter, settings.disabled,
        records, sortMode, sortAscending, sorting, onlyFailed, checkResults) {
        val filtered = ordered.filter { row -> sourceMatches(row.name, groupOf(row), row.snapshot.kind,
            effectiveEnabled(row), hasLogin(row), query, groupFilter, statusFilter) &&
            (!onlyFailed || checkResults[row.id]?.ok == false) }
        // Drag reorder always works on the manual order; other modes are a
        // view ordering until the user solidifies them from the sort dialog.
        if (sorting) filtered else {
            val rank = ordered.withIndex().associate { it.value.id to it.index }
            sortedByMode(filtered, sortMode, sortAscending) { row ->
                SourceSortKey(row.name, records[row.id]?.respondTimeMs,
                    records[row.id]?.weight ?: 0, rank[row.id] ?: Int.MAX_VALUE)
            }
        }
    }
    // Prune selections whose source was deleted/refreshed away.
    LaunchedEffect(all) {
        val alive = all.mapTo(hashSetOf()) { it.id }
        if (selected.any { it !in alive }) selected = selected intersect alive
    }
    val groups = remember(all, records) { sourceGroupCounts(all.map { groupOf(it) }) }
    val enabledCount = all.count { effectiveEnabled(it) }
    val emptyState = sourceCatalogEmptyState(all.size, enabledCount)
    val importer = rememberReadingImport(vm) { message = it }
    fun localOf(source: SearchSource): LocalSource? =
        local.entries.firstOrNull { "py:${it.path}" == source.id || it.id == source.id }

    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val ids = exportIds; exportIds = emptyList()
        if (uri != null && ids.isNotEmpty()) task {
            withContext(Dispatchers.IO) {
                val legado = ids.filter { it.startsWith("legado:") }
                val bytes = when {
                    legado.size == ids.size && legado.size == 1 -> LegadoStore.read(legado.single())
                    legado.isNotEmpty() -> SourceEditModel.prettyArray(legado.map { LegadoStore.read(it) })
                    else -> File(local.entries.firstOrNull { it.id == ids.single() }?.path
                        ?: error("脚本已移除")).readText()
                }
                context.contentResolver.openOutputStream(uri, "wt")?.use {
                    it.write(bytes.toByteArray())
                } ?: error("无法写入导出文件")
            }
            message = "已导出 ${ids.size} 个书源" + exportNote
            exportNote = ""
        }
    }
    fun export(rows: List<SearchSource>) {
        // Only Legado JSON and local Python files can be written out; subscription
        // rows have no local payload and must be skipped, not fail as "脚本已移除".
        val legado = rows.filter { it.snapshot.kind == "LEGADO" }
        val localPy = rows.filter { it.snapshot.kind != "LEGADO" && localOf(it) != null }
        val usable = if (legado.isNotEmpty()) legado else localPy.take(1)
        if (usable.isEmpty()) { message = "没有可导出的书源（订阅源请在接口管理中导出）"; return }
        val skipped = rows.size - usable.size
        exportNote = if (skipped > 0) "，跳过 $skipped 个（Python/订阅源不进 JSON 导出）" else ""
        exportIds = usable.map { if (it.snapshot.kind == "LEGADO") it.id else localOf(it)!!.id }
        val name = if (usable.size == 1) SourceEditModel.exportFileName(usable.single().name)
            else "映舟书源-${usable.size}个"
        try { exporter.launch(name + if (usable.singleOrNull()?.snapshot?.kind == "PYTHON") ".py" else ".json") }
        catch (_: android.content.ActivityNotFoundException) {
            exportNote = ""; message = "没有可用的文件选择器"
        }
    }
    fun share(row: SearchSource) = task {
        val text = SourceEditModel.pretty(LegadoStore.read(row.id))
        val intent = Intent(Intent.ACTION_SEND).setType("application/json")
            .putExtra(Intent.EXTRA_SUBJECT, row.name).putExtra(Intent.EXTRA_TEXT, text)
        try { context.startActivity(Intent.createChooser(intent, "分享书源")) }
        catch (_: android.content.ActivityNotFoundException) { message = "没有可用的分享应用" }
    }
    fun openEditor(row: SearchSource) = task { editing = row to LegadoStore.read(row.id) }
    fun testSource(row: SearchSource) = task {
        val started = System.currentTimeMillis()
        // No searchUrl: validate discovery instead of failing a search test.
        val (ok, summary, kind) = if (!row.searchable) {
            val home = TvBoxJson.home(withTimeout(65_000) { BookRules.explore(row.id) })
            val found = home.classes.isNotEmpty() || home.list.isNotEmpty()
            Triple(found, "发现 ${home.classes.size} 分类 · ${home.list.size} 本" +
                if (found) "" else "，检查发现地址与列表规则或先登录", "explore")
        } else {
            // Archive 校验口径：用定义里的 checkKeyWord 搜索并判结果。
            val verdict = withTimeout(65_000) { BookRules.checkSource(row.id) }
            Triple(verdict.ok, verdict.summary, "search")
        }
        val respondMs = (System.currentTimeMillis() - started).toInt().coerceAtLeast(1)
        validateNotes = validateNotes + (row.id to dev.yingzhou.app.reader.validateSubtitle(ok,
            "$summary · ${respondMs}ms"))
        // 单源校验与批量校验同口径落盘：重启后行内仍有结论、失败筛选能命中。
        // 旧版只写内存 validateNotes，退出管理页再进结论就没了。
        val result = dev.yingzhou.app.reader.legado.SourceBatchCheck.Result(
            row.id, ok, summary, respondMs, System.currentTimeMillis(), kind)
        checkResults = dev.yingzhou.app.reader.legado.SourceBatchCheck
            .mergeResults(checkResults, listOf(result))
        withContext(Dispatchers.IO) { checkStore.save(checkResults) }
        message = "「${row.name}」校验${if (ok) "通过" else "未通过"}：$summary"
    }
    fun toggleExplore(row: SearchSource, turnOn: Boolean) = task {
        val obj = org.json.JSONObject(LegadoStore.read(row.id))
        obj.put("enabledExplore", turnOn)
        LegadoStore.replace(row, obj.toString())
        vm.refreshSources()
        message = "「${row.name}」发现已${if (turnOn) "启用" else "关闭"}"
    }

    // 书源管理无顶栏（已删勿加回）：页头在内容区，导入/更多/批量动作都在这一行。
    Scaffold(containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).statusBarsPadding()
            .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 760.dp).fillMaxWidth()
            .padding(horizontal = 14.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (selecting) "已选 ${selected.size} 个" else "书源管理",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${shown.size} 个书源 · $enabledCount 个启用" +
                    if (sorting) " · 按住拖拽手柄排序"
                    else if (selecting) " · 点选或长按多选" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            if (selecting) {
                TextButton(onClick = { selected = shown.map { it.id }.toSet() },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("全选") }
                TextButton(onClick = { selecting = false; selected = emptySet() },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("完成") }
            } else {
                Box {
                    TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = { adding = true },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("add"), null, Modifier.size(18.dp))
                        Text("导入")
                    }
                    SourceImportMenu(adding, { adding = false }, importer)
                }
                Box {
                    IconButton(enabled = !busy, onClick = { more = true },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("more"), "更多书源操作") }
        DropdownMenu(more, { more = false }, shape = RoundedCornerShape(22.dp),
            containerColor = colors.surface,
            border = BorderStroke(1.dp, colors.primary.copy(.45f))) {
            Spacer(Modifier.height(2.dp))
            DropdownMenuItem(text = { Text("批量管理") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), null) },
                onClick = { more = false; selecting = true; sorting = false })
            DropdownMenuItem(text = { Text(if (sorting) "完成排序" else "拖拽排序") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("sort"), null) },
                onClick = { more = false; sorting = !sorting
                    if (sorting) { query = ""; groupFilter = null
                        statusFilter = SourceStatusFilter.ALL } })
            DropdownMenuItem(text = { Text("排序方式：${sortMode.label}" +
                if (sortMode == SourceSortMode.MANUAL && sortAscending) ""
                else if (sortAscending) "（升序）" else "（降序）") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("sort"), null) },
                onClick = { more = false; sortDialog = true })
            DropdownMenuItem(text = { Text("批量校验全部书源") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), null) },
                onClick = { more = false
                    selected = all.filter { it.snapshot.kind == "LEGADO" }.map { it.id }.toSet()
                    selecting = true; batchDialog = true })
            DropdownMenuItem(text = { Text("导出全部 JSON 书源") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("copy"), null) },
                onClick = { more = false
                    export(all.filter { it.snapshot.kind == "LEGADO" }) })
            DropdownMenuItem(text = { Text("接口管理") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("settings"), null) },
                onClick = { more = false; onInterfaces() })
        }

                }
            }
        }
        if (!sorting) {
            SourceSearchField(query) { query = it.take(128) }
            if (groups.size > 1) Row(Modifier.fillMaxWidth().padding(top = 8.dp)
                .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReaderChoiceChip("全部分组 ${all.size}", selected = groupFilter == null, onClick = { groupFilter = null })
                groups.forEach { (group, count) ->
                    ReaderChoiceChip("$group $count", selected = groupFilter == group, onClick = { groupFilter = if (groupFilter == group) null else group })
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)
                .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceStatusFilter.entries.forEach { status ->
                    ReaderChoiceChip(status.label, selected = statusFilter == status, onClick = { statusFilter = status })
                }
                if (checkResults.values.any { !it.ok }) ReaderChoiceChip("校验失败 ${checkResults.values.count { !it.ok }}", selected = onlyFailed, onClick = { onlyFailed = !onlyFailed })
            }
        }
        if (sorting) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ReaderSectionHeader("拖拽排序", "按住每行右侧手柄上下拖动", Modifier.weight(1f))
            TextButton(onClick = { sorting = false },
                modifier = Modifier.heightIn(min = 48.dp)) { Text("完成排序") }
        }
        if (busy || !state.loaded || state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.catalogError.isNotBlank()) {
            Surface(Modifier.fillMaxWidth().padding(vertical = 6.dp), color = colors.errorContainer,
                contentColor = colors.onErrorContainer, shape = RoundedCornerShape(8.dp)) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("${state.catalogError}。书源列表和启用状态保留。",
                        style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { vm.refreshSources(force = true) },
                        enabled = !state.refreshing) {
                        Text(if (state.refreshing) "正在重试…" else "重试读取书源") }
                }
            }
        }
        if (emptyState == SourceCatalogEmptyState.ALL_DISABLED) {
            dev.yingzhou.app.ui.InlineEmptyState(
                "没有启用的书源", "下方书源仍保留，可用开关重新启用。",
                icon = dev.yingzhou.app.ui.appGlyph("source"),
                modifier = Modifier.padding(vertical = 6.dp))
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (emptyState == SourceCatalogEmptyState.NO_SOURCES && state.loaded &&
                state.catalogError.isBlank()) item { EmptyReadingSources(importer) }
            if (shown.isEmpty() && all.isNotEmpty()) item {
                dev.yingzhou.app.ui.InlineEmptyState(
                    "没有匹配的书源", "换个关键词，或清除筛选看全部。",
                    icon = dev.yingzhou.app.ui.appGlyph("search"),
                    actionLabel = "清除筛选",
                    onAction = { query = ""; groupFilter = null
                        statusFilter = SourceStatusFilter.ALL })
            }
            itemsIndexed(shown, key = { _, row -> row.id }, contentType = { _, _ -> "source" }) { index, row ->
                val enabled = effectiveEnabled(row)
                SourcePaperRow(
                    row = row, record = records[row.id], enabled = enabled, active = !busy, validateNote = validateNotes[row.id].orEmpty(),
                    sorting = sorting, selecting = selecting, checked = row.id in selected,
                    onOpen = {
                        if (selecting) selected = if (row.id in selected) selected - row.id
                            else selected + row.id
                        else if (enabled) onDiscover(row)
                        else message = "「${row.name}」已停用，请先启用"
                    },
                    onLongPress = {
                        if (!sorting) { selecting = true
                            selected = if (row.id in selected) selected - row.id else selected + row.id }
                    },
                    onEdit = {
                        if (row.snapshot.kind == "LEGADO") openEditor(row) else renaming = row
                    },
                    onToggle = { turnOn -> task { applyEnabled(listOf(row), turnOn) } },
                    onDrag = { offset, rowPx, end ->
                        when (end) {
                            1 -> { // drag finished: persist the draft order
                                val order = draftOrder ?: ordered.map { it.id }
                                draftOrder = null
                                task { preferences.reorder(order) }
                                0
                            }
                            2 -> { draftOrder = null; 0 } // cancelled: revert
                            else -> {
                                val base = draftOrder ?: ordered.map { it.id }
                                val from = base.indexOf(row.id)
                                val to = dragTargetIndex(from, offset, rowPx, base.size)
                                draftOrder = moved(base, from, to)
                                to - from
                            }
                        }
                    },
                    menu = { dismiss ->
                        SourceRowMenu(row, enabled, hasLogin(row),
                            records[row.id]?.exploreEnabled ?: true, dismiss,
                            open = { onDiscover(row) },
                            edit = { if (row.snapshot.kind == "LEGADO") openEditor(row)
                                else renaming = row },
                            test = { testSource(row) },
                            debug = { debugFor = row },
                            toggleExplore = { turnOn -> toggleExplore(row, turnOn) },
                            login = { loginFor = row },
                            copy = { task {
                                val created = LegadoStore.addCopy(row)
                                message = "已复制为「${created.name}」"
                            } },
                            export = { export(listOf(row)) },
                            share = { share(row) },
                            delete = { deleting = listOf(row) },
                            interfaces = onInterfaces)
                    })
            }
        }
        if (selecting) Surface(color = colors.surface.copy(.95f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f)),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)) {
            Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                val rows = all.filter { it.id in selected }
                // Pass only ids that still exist; stale selections must not
                // accumulate ghost entries in the persisted disabled set.
                TextButton(enabled = !busy && rows.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    task { applyEnabled(rows, true) } }) { Text("启用") }
                TextButton(enabled = !busy && rows.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    task { applyEnabled(rows, false) } }) { Text("停用") }
                TextButton(enabled = !busy && rows.any { it.snapshot.kind == "LEGADO" }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    task { rows.filter { it.snapshot.kind == "LEGADO" }.forEach { row ->
                        val obj = org.json.JSONObject(LegadoStore.read(row.id)); obj.put("enabledExplore", true)
                        LegadoStore.replace(row, obj.toString()) }
                        vm.refreshSources(); message = "已启用所选书源的发现" } }) { Text("开发现") }
                TextButton(enabled = !busy && rows.any { it.snapshot.kind == "LEGADO" }, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    task { rows.filter { it.snapshot.kind == "LEGADO" }.forEach { row ->
                        val obj = org.json.JSONObject(LegadoStore.read(row.id)); obj.put("enabledExplore", false)
                        LegadoStore.replace(row, obj.toString()) }
                        vm.refreshSources(); message = "已关闭所选书源的发现" } }) { Text("关发现") }
                TextButton(enabled = !busy && rows.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { export(rows) }) { Text("导出") }
                TextButton(enabled = !busy && rows.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp),
                    onClick = { deleting = rows }) {
                    Text("删除", color = colors.error) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically) {
                val rows = all.filter { it.id in selected }
                TextButton(enabled = !busy && rows.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    sortModeName = SourceSortMode.MANUAL.name; sortAscending = true
                    task { preferences.reorder(pinToEdge(all.map { it.id }, selected, top = true))
                        message = "已置顶 ${rows.size} 个书源" } }) { Text("置顶") }
                TextButton(enabled = !busy && rows.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    sortModeName = SourceSortMode.MANUAL.name; sortAscending = true
                    task { preferences.reorder(pinToEdge(all.map { it.id }, selected, top = false))
                        message = "已置底 ${rows.size} 个书源" } }) { Text("置底") }
                TextButton(enabled = !busy && rows.any { it.snapshot.kind == "LEGADO" },
                    onClick = { groupDialog = true }) { Text("加/移分组") }
                TextButton(enabled = !batchRunning && rows.any { it.snapshot.kind == "LEGADO" },
                    onClick = { batchDialog = true }) { Text("批量校验") }
            }
            }
        }
    } }

    if (batchDialog) {
        var concurrency by remember { mutableIntStateOf(5) }
        var checkSearch by remember { mutableStateOf(true) }
        var checkExplore by remember { mutableStateOf(false) }
        val targets = all.filter { it.id in selected && it.snapshot.kind == "LEGADO" }
        AlertDialog(
            onDismissRequest = { if (!batchRunning || batchEscape) batchDialog = false },
            title = { Text("批量校验 ${targets.size} 个书源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderSectionHeader("并发数", "同时校验的书源数，越大越快也越吃网络")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 3, 5, 10).forEach { value ->
                            ReaderChoiceChip("$value", selected = concurrency == value, onClick = { concurrency = value }, enabled = !batchRunning)
                        }
                    }
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checkSearch, { checkSearch = it }, enabled = !batchRunning)
                        Text("搜索校验（checkKeyWord）")
                    }
                    Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checkExplore, { checkExplore = it }, enabled = !batchRunning)
                        Text("发现校验（分类/列表）")
                    }
                    Text("校验不弹窗：需要验证码/登录的源会标注需人工验证。结果保存在行内，响应时间回写书源。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                    batchProgress?.let { progress ->
                        LinearProgressIndicator(
                            progress = { if (progress.total == 0) 0f
                                else progress.done.toFloat() / progress.total },
                            modifier = Modifier.fillMaxWidth())
                        Text("已校验 ${progress.done}/${progress.total} · 通过 ${progress.ok} · 失败 ${progress.failed}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (batchEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                }
            },
            confirmButton = {
                if (batchRunning) TextButton(onClick = { batchJob?.cancel() }) { Text("取消校验") }
                else TextButton(enabled = targets.isNotEmpty() && (checkSearch || checkExplore),
                    onClick = {
                        batchRunning = true; batchProgress = null
                        batchJob = scope.launch {
                            try {
                                val results = dev.yingzhou.app.reader.legado.SourceBatchCheck.run(
                                    targets.map { it.id },
                                    dev.yingzhou.app.reader.legado.SourceBatchCheck.Options(
                                        concurrency, checkSearch, checkExplore),
                                    onResult = { result ->
                                        checkResults = dev.yingzhou.app.reader.legado.SourceBatchCheck
                                            .mergeResults(checkResults, listOf(result))
                                        validateNotes = validateNotes + (result.sourceId to
                                            dev.yingzhou.app.reader.validateSubtitle(
                                                result.ok, result.summary + " · ${result.respondMs}ms"))
                                    },
                                    onProgress = { batchProgress = it })
                                checkResults = dev.yingzhou.app.reader.legado.SourceBatchCheck
                                    .mergeResults(checkResults, results)
                                withContext(Dispatchers.IO) { checkStore.save(checkResults) }
                                vm.refreshSources()
                                message = "批量校验完成：通过 ${results.count { it.ok }} · 失败 ${results.count { !it.ok }}"
                            } catch (e: CancellationException) {
                                withContext(Dispatchers.IO) { checkStore.save(checkResults) }
                                message = "批量校验已取消，已完成结果已保存"
                            } catch (e: Exception) {
                                message = e.message?.take(300) ?: "批量校验失败"
                            } finally { batchRunning = false }
                        }
                    }) { Text("开始校验") }
            },
            dismissButton = {
                TextButton(enabled = !batchRunning || batchEscape, modifier = Modifier.heightIn(min = 48.dp), onClick = { batchDialog = false }) { Text("关闭") }
            })
    }

    editing?.let { (source, raw) ->
        ReadingSourceEditorScreen(source, raw, dismiss = { editing = null }) { message = it }
    }
    renaming?.let { source ->
        ReadingSourceEditor(source, null, dismiss = { renaming = null }) { name, _ -> task {
            val old = localOf(source) ?: error("书源已移除")
            AppGraph.content.local.update(old.id, LocalSourceDraft(name, old.kind, old.url,
                old.sourceKey, old.extString, old.headerJSON, old.httpKind))
            vm.refreshSources()
            renaming = null
        } }
    }
    loginFor?.let { source -> ReadingLoginDialog(source.id, source.name) { loginFor = null } }
    debugFor?.let { source ->
        ReadingSourceDebugDialog(source.id, source.name) { debugFor = null }
    }
    if (sortDialog) AlertDialog(onDismissRequest = { sortDialog = false },
        title = { Text("排序方式") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SourceSortMode.entries.forEach { mode ->
                ReaderChoiceRow(mode.label, selected = sortMode == mode,
                    onClick = {
                        sortModeName = mode.name; sortAscending = defaultAscending(mode) },
                    trailing = {
                        if (sortMode == mode) TextButton(onClick = {
                            sortAscending = !sortAscending },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (sortAscending) "升序 ↑" else "降序 ↓",
                                color = colors.onPrimary) }
                    })
            }
            Text("名称/响应时间/权重为视图排序，不改手动顺序；响应时间未测的源始终排最后。" +
                "点「固化」把当前排序写成手动顺序。",
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        } },
        confirmButton = { TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
            sortDialog = false
            task {
                val rank = ordered.withIndex().associate { it.value.id to it.index }
                val solid = sortedByMode(all, sortMode, sortAscending) { row ->
                    SourceSortKey(row.name, records[row.id]?.respondTimeMs,
                        records[row.id]?.weight ?: 0, rank[row.id] ?: Int.MAX_VALUE) }
                preferences.reorder(solid.map { it.id })
                sortModeName = SourceSortMode.MANUAL.name; sortAscending = true
                message = "已按${sortMode.label}固化为手动顺序"
            }
        }) { Text("固化为手动顺序") } },
        dismissButton = { TextButton(onClick = { sortDialog = false }) { Text("完成") } })
    if (groupDialog) {
        var groupText by remember { mutableStateOf("") }
        val rows = all.filter { it.id in selected && it.snapshot.kind == "LEGADO" }
        fun applyGroups(add: Boolean) {
            val names = parseGroups(groupText)
            if (names.isEmpty() || rows.isEmpty()) return
            groupDialog = false
            task {
                rows.forEach { row ->
                    val obj = org.json.JSONObject(LegadoStore.read(row.id))
                    val current = obj.optString("bookSourceGroup")
                    obj.put("bookSourceGroup", if (add) editGroups(current, names, emptyList())
                        else editGroups(current, emptyList(), names))
                    LegadoStore.replace(row, obj.toString())
                }
                vm.refreshSources()
                message = "已为 ${rows.size} 个书源${if (add) "加入" else "移出"}分组「${names.joinToString("、")}」"
            }
        }
        AlertDialog(onDismissRequest = { groupDialog = false },
            title = { Text("批量分组（${rows.size} 个 JSON 书源）") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(groupText, { groupText = it.take(256) },
                    Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("分组名") },
                    placeholder = { Text("多个分组用逗号分隔") }, colors = yzOutlinedTextFieldColors(), shape = YzShape.prowControl)
                if (groups.isNotEmpty()) Text("现有分组：" +
                    groups.joinToString("、") { it.first },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            } },
            confirmButton = { Row {
                TextButton(enabled = !busy && parseGroups(groupText).isNotEmpty(),
                    onClick = { applyGroups(add = false) }) { Text("移出分组") }
                TextButton(enabled = !busy && parseGroups(groupText).isNotEmpty(),
                    onClick = { applyGroups(add = true) }) { Text("加入分组") }
            } },
            dismissButton = { TextButton(onClick = { groupDialog = false }) { Text("取消") } })
    }
    if (deleting.isNotEmpty()) {
        val rows = deleting
        AlertDialog(onDismissRequest = { deleting = emptyList() },
            title = { Text(if (rows.size == 1) "删除这个书源？" else "删除 ${rows.size} 个书源？") },
            text = { Text("将移除${if (rows.size == 1) "「${rows.single().name}」"
                else rows.take(5).joinToString("、") { "「${it.name}」" } +
                    if (rows.size > 5) " 等" else ""}。书架和阅读记录会保留。" +
                if (rows.any { it.snapshot.kind == "LEGADO" }) "如需保留规则，请先导出 JSON。" else "") },
            confirmButton = { TextButton(onClick = { task {
                val legadoIds = rows.filter { it.snapshot.kind == "LEGADO" }.map { it.id }.toSet()
                if (legadoIds.isNotEmpty()) LegadoStore.deleteMany(legadoIds)
                rows.filter { it.snapshot.kind != "LEGADO" }.forEach { row ->
                    localOf(row)?.let { AppGraph.content.local.remove(it.id) }
                }
                preferences.forget(rows.map { it.id })
                // 校验结论随源一起清：否则「校验失败 N」永远含已删源，
                // 重启后从落盘结果里又冒出来。
                val gone = rows.map { it.id }.toSet()
                if (checkResults.keys.any { it in gone }) {
                    checkResults = checkResults - gone
                    withContext(Dispatchers.IO) { checkStore.save(checkResults) }
                }
                validateNotes = validateNotes - gone
                selected = selected - gone
                deleting = emptyList()
                vm.refreshSources()
                message = "已删除 ${rows.size} 个书源"
            } }) { Text("删除", color = colors.error) } },
            dismissButton = { TextButton(onClick = { deleting = emptyList() }) { Text("取消") } })
    }
    if (message.isNotBlank()) AlertDialog(onDismissRequest = { message = "" },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { message = "" }) { Text("确定") } })
}

@Composable
private fun SourceRowMenu(row: SearchSource, enabled: Boolean, hasLogin: Boolean,
    exploreEnabled: Boolean,
    dismiss: () -> Unit, open: () -> Unit, edit: () -> Unit, test: () -> Unit,
    debug: () -> Unit,
    toggleExplore: (Boolean) -> Unit,
    login: () -> Unit, copy: () -> Unit, export: () -> Unit, share: () -> Unit,
    delete: () -> Unit, interfaces: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val legado = row.snapshot.kind == "LEGADO"
    val editable = legado || row.groupId == "local"
    DropdownMenu(true, dismiss, shape = RoundedCornerShape(22.dp),
        containerColor = colors.surface, border = BorderStroke(1.dp, colors.primary.copy(.45f))) {
        DropdownMenuItem(text = { Text(if (enabled) "打开发现" else "已停用，请先启用") },
            leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("book"), null) },
            enabled = enabled, onClick = { dismiss(); open() })
        if (editable) {
            DropdownMenuItem(text = { Text(if (legado) "编辑书源" else "编辑名称") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("edit"), null) },
                onClick = { dismiss(); edit() })
        }
        if (legado) {
            DropdownMenuItem(text = { Text(if (row.searchable) "校验 / 测试搜索" else "校验 / 测试发现") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), null) },
                onClick = { dismiss(); test() })
            DropdownMenuItem(text = { Text("调试链路（搜索→正文）") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("code"), null) },
                onClick = { dismiss(); debug() })
            DropdownMenuItem(text = { Text(if (exploreEnabled) "关闭发现" else "启用发现") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph(if (exploreEnabled) "eye-off" else "eye"), null) },
                onClick = { dismiss(); toggleExplore(!exploreEnabled) })
            // No loginUrl/loginUi/loginCheckJs: no login entry at all.
            if (hasLogin) DropdownMenuItem(text = { Text("登录 / 账号设置") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("user"), null) },
                onClick = { dismiss(); login() })
            DropdownMenuItem(text = { Text("复制书源") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("copy"), null) },
                onClick = { dismiss(); copy() })
            DropdownMenuItem(text = { Text("分享 JSON") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("push"), null) },
                onClick = { dismiss(); share() })
        }
        if (editable) {
            DropdownMenuItem(text = { Text(if (legado) "导出完整 JSON" else "导出 Python") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("folder"), null) },
                onClick = { dismiss(); export() })
            DropdownMenuItem(text = { Text("删除书源", color = colors.error) },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("delete"), null,
                    tint = colors.error) },
                onClick = { dismiss(); delete() })
        } else {
            DropdownMenuItem(text = { Text("管理所属订阅") },
                leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("settings"), null) },
                onClick = { dismiss(); interfaces() })
        }
    }
}

@Composable
private fun SourceSearchField(query: String, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.surface.copy(.73f), contentColor = colors.onSurface) {
        BasicTextField(query, onChange, Modifier.fillMaxWidth(), singleLine = true,
            cursorBrush = SolidColor(colors.primary),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface)) { field ->
            Row(Modifier.heightIn(min = 56.dp).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(18.dp),
                    tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (query.isEmpty()) Text("搜索书源、分组或类型",
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    field()
                }
                if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("close"), "清空搜索") }
            }
        }
    }
}

@Composable
private fun SourceImportMenu(open: Boolean, dismiss: () -> Unit, select: (ReadingImportKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(open, dismiss, shape = RoundedCornerShape(22.dp), containerColor = colors.surface,
        border = BorderStroke(1.dp, colors.primary.copy(.45f))) {
        ReadingImportKind.entries.forEach { kind ->
            DropdownMenuItem(text = { Text(kind.label) },
                leadingIcon = { SourceImportIcon(kind) },
                onClick = { dismiss(); select(kind) })
        }
    }
}

@Composable
private fun SourceImportIcon(kind: ReadingImportKind) {
    Icon(when (kind) {
        ReadingImportKind.File -> dev.yingzhou.app.ui.appGlyph("folder")
        ReadingImportKind.Url -> dev.yingzhou.app.ui.appGlyph("link")
        ReadingImportKind.Paste -> dev.yingzhou.app.ui.appGlyph("paste")
    }, null, Modifier.size(20.dp))
}

@Composable
private fun EmptyReadingSources(select: (ReadingImportKind) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.sheet), color = colors.surface.copy(.72f),
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .55f))) {
        Column(Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("还没有书源", style = MaterialTheme.typography.titleMedium)
            Text("从手机选择 .json、.txt 或小说 .py 文件，也可以用网址或粘贴 JSON 导入。",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            ReadingImportKind.entries.forEach { kind ->
                val primary = kind == ReadingImportKind.File
                Button(onClick = { select(kind) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = if (primary) ButtonDefaults.buttonColors()
                        else ButtonDefaults.buttonColors(
                            containerColor = colors.primaryContainer,
                            contentColor = colors.onPrimaryContainer)) {
                    SourceImportIcon(kind); Spacer(Modifier.width(8.dp)); Text(kind.label)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SourcePaperRow(
    row: SearchSource, record: ImportRecord?, enabled: Boolean, active: Boolean, validateNote: String = "",
    sorting: Boolean, selecting: Boolean, checked: Boolean,
    onOpen: () -> Unit, onLongPress: () -> Unit, onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDrag: (offsetPx: Float, rowPx: Float, end: Int) -> Int,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = when (row.snapshot.kind) { "LEGADO" -> "JSON"; "PYTHON" -> "Python"; else -> row.snapshot.kind }
    val editable = row.snapshot.kind == "LEGADO" || row.groupId == "local"
    var menuOpen by remember(row.id) { mutableStateOf(false) }
    var dragOffset by remember(row.id) { mutableFloatStateOf(0f) }
    val currentOnDrag by rememberUpdatedState(onDrag)
    var rowPx by remember(row.id) { mutableFloatStateOf(0f) }
    val dragging = dragOffset != 0f
    Surface(Modifier.fillMaxWidth()
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffset }
            .onGloballyPositioned { rowPx = it.size.height.toFloat() },
        shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
        color = if (checked) colors.primary else
            dev.yingzhou.app.ui.appearance.pageAppearanceColor(dense = true, surface = colors.surface),
        contentColor = if (checked) colors.onPrimary else colors.onSurface,
        border = if (checked) BorderStroke(1.5.dp, colors.primary) else null,
        shadowElevation = if (dragging) 8.dp else 0.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                if (checked) Text("✓", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = colors.onPrimary)
                Checkbox(checked, { onOpen() }, enabled = active,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    colors = CheckboxDefaults.colors(
                        checkedColor = colors.onPrimary, checkmarkColor = colors.primary,
                        uncheckedColor = colors.onSurfaceVariant))
            }
            else Surface(shape = CircleShape,
                color = if (enabled) colors.primary.copy(.14f) else colors.surfaceVariant,
                contentColor = if (enabled) colors.primary else colors.onSurfaceVariant) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    Text(row.name.trim().take(1).ifBlank { "源" },
                        style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)
                    .combinedClickable(enabled = active, onClick = onOpen, onLongClick = onLongPress)
                    .heightIn(min = 48.dp).padding(vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // 状态点 + 文案成对：启用/发现开/发现关/无发现/停用一眼可辨，
                    // 不再只有一颗无字小点（无发现时旧版直接不显示）。
                    val status = dev.yingzhou.app.reader.sourceStatus(
                        enabled, record?.exploreDeclared == true, record?.exploreEnabled ?: true)
                    val tone = dev.yingzhou.app.reader.sourceDotTone(status)
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .background(colors.surfaceVariant.copy(alpha = .55f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(8.dp).background(
                            when (tone) {
                                dev.yingzhou.app.reader.SourceDotTone.ON -> colors.primary
                                dev.yingzhou.app.reader.SourceDotTone.WARN -> colors.error
                                dev.yingzhou.app.reader.SourceDotTone.MUTED -> colors.outline
                            }, CircleShape))
                        Text(status.label, style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant, maxLines = 1)
                    }
                    Text(row.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (checked) colors.onPrimary else if (enabled) colors.onSurface else colors.onSurfaceVariant)
                }
                if (validateNote.isNotBlank()) Text(validateNote, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall,
                    color = if (validateNote.startsWith("校验通过")) colors.primary else colors.error)
                Text(buildString {
                    append(type); append(" · ")
                    append(record?.group?.ifBlank { "未分组" } ?: row.groupName)
                    record?.host?.takeIf { it.isNotBlank() }?.let { append(" · "); append(it) }
                    if (record?.hasLogin == true) append(" · 需登录")
                    record?.weight?.takeIf { it != 0 }?.let { append(" · 权重$it") }
                    record?.respondTimeMs?.let { append(" · ${it}ms") }
                    if (record?.exploreEnabled == false) append(" · 发现已关")
                    if (!enabled) append(" · 已停用")
                }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (checked) colors.onPrimary.copy(alpha = .85f)
                        else colors.onSurfaceVariant)
            }
            if (sorting) {
                Icon(dev.yingzhou.app.ui.appGlyph("drag"), "拖拽排序 ${row.name}",
                    Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(12.dp)
                        .pointerInput(row.id, rowPx) {
                            detectVerticalDragGestures(
                                onDragEnd = { currentOnDrag(dragOffset, rowPx, 1); dragOffset = 0f },
                                onDragCancel = { currentOnDrag(dragOffset, rowPx, 2); dragOffset = 0f },
                            ) { change, amount ->
                                change.consume()
                                dragOffset += amount
                                val steps = currentOnDrag(dragOffset, rowPx, 0)
                                if (steps != 0 && rowPx > 0f) dragOffset -= steps * rowPx
                            }
                        },
                    tint = colors.onSurfaceVariant)
            } else {
                YzSwitch(enabled, onToggle, enabled = active,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp))
                if (editable && !selecting) IconButton(onClick = onEdit, enabled = active,
                    modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("edit"), "编辑${row.name}", Modifier.size(22.dp))
                }
                if (!selecting) Box {
                    IconButton(onClick = { menuOpen = true }, enabled = active,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("more"), "管理${row.name}", Modifier.size(20.dp))
                    }
                    if (menuOpen) menu { menuOpen = false }
                }
            }
        }
    }
}
