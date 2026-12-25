package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.*
import dev.yingzhou.app.ui.InlineEmptyState

@Composable
fun CustomSourcesScreen(onBack: () -> Unit, onSelected: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val vm: CustomSourcesViewModel = viewModel(factory = remember(context) {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                CustomSourcesViewModel(LocalSourceStore.get(context)) as T
        }
    })
    CustomSourcesContent(vm, onBack, onSelected)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomSourcesContent(vm: CustomSourcesViewModel, onBack: () -> Unit, onSelected: () -> Unit) {
    val state by vm.state.collectAsState()
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val message by vm.message.collectAsState()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<LocalSource?>(null) }
    var deleting by remember { mutableStateOf<LocalSource?>(null) }
    var cloning by remember { mutableStateOf<LocalSource?>(null) }
    var rename by remember { mutableStateOf(false) }
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    val enabled = !busy && state.loaded && state.error.isBlank()
    val snackbar = remember { SnackbarHostState() }
    var sorting by remember { mutableStateOf(false) }
    val fullList = query.isBlank() && filter == 0
    val canSort = sorting && fullList && enabled
    val listState = rememberLazyListState()
    val drag = remember { CustomSourceDragState() }
    var listTop by remember { mutableFloatStateOf(0f) }
    val edge = with(LocalDensity.current) { 64.dp.toPx() }
    val scrollStep = with(LocalDensity.current) { 16.dp.toPx() }
    val latestState by rememberUpdatedState(state)
    val latestCanSort by rememberUpdatedState(canSort)
    val visibleEntries = state.entries.filter { record ->
        (filter == 0 || (filter == 1 && record.kind != LocalSourceKind.HTTP) || (filter == 2 && record.kind == LocalSourceKind.HTTP)) &&
            (record.name.contains(query, true) || record.sourceKey.contains(query, true) ||
                record.path.substringAfterLast('/').contains(query, true))
    }
    val entries = if (drag.id != null && canSort) {
        val byId = state.entries.associateBy { it.id }
        drag.ids.mapNotNull { byId[it] }
    } else visibleEntries
    fun finishDrag() {
        val ids = drag.ids.toList()
        val shouldSave = drag.id != null && latestCanSort && ids != latestState.entries.map { it.id }
        drag.cancel()
        if (shouldSave) vm.reorder(ids)
    }
    LaunchedEffect(fullList, enabled, sorting) { if (!fullList) sorting = false; if (!canSort) drag.cancel() }
    LaunchedEffect(state.entries) {
        // A concurrent import/delete/edit invalidates the preview instead of overwriting the new list.
        if (drag.id != null && state.entries != drag.originalEntries) drag.cancel()
    }
    LaunchedEffect(drag.id) {
        while (drag.id != null) {
            withFrameNanos { }
            if (!latestCanSort) { drag.cancel(); break }
            val info = listState.layoutInfo
            val delta = when {
                drag.pointerY < info.viewportStartOffset + edge -> -scrollStep
                drag.pointerY > info.viewportEndOffset - edge -> scrollStep
                else -> 0f
            }
            if (delta != 0f) listState.scrollBy(delta)
            drag.hitTest(listState.layoutInfo)
        }
    }
    LaunchedEffect(message) { if (message.isNotBlank()) { snackbar.showSnackbar(message); vm.message.value = "" } }
    val canEdit = enabled && drag.id == null
    Scaffold(containerColor = Color.Transparent, topBar = {
        SettingsSubPageHeader("自定义站源",
            "${state.groupName} · ${state.entries.size} 个站源", onBack) {
            MediaAction(dev.yingzhou.app.ui.appGlyph("add"), "导入站源", canEdit, tint = MaterialTheme.colorScheme.primary) {
                vm.error.value = ""
                adding = true
            }
        }
    }, snackbarHost = { dev.yingzhou.app.ui.YzSnackbarHost(snackbar) }) { padding ->
        SettingsInnerPageFrame(Modifier.padding(padding)) {
        LazyColumn(Modifier.fillMaxSize().consumeWindowInsets(padding).imePadding()
            .onGloballyPositioned { listTop = it.positionInRoot().y },
            state = listState, contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    MediaQuery(query, { query = it }, "搜索站源名称")
                    MediaTabs(listOf("全部", "本地脚本", "HTTP 站源"), filter) { filter = it }
                    MediaDivider()
                }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(state.groupName, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${entries.size} 项", Modifier.padding(horizontal = 8.dp),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    MediaAction(dev.yingzhou.app.ui.appGlyph("edit"), "重命名接口", canEdit) { rename = true }
                    if (sorting && fullList) {
                        TextButton(onClick = { sorting = false; drag.cancel() }, enabled = canEdit) { Text("完成排序") }
                    } else if (state.entries.size > 1) {
                        MediaAction(dev.yingzhou.app.ui.appGlyph("order"), "排序", canEdit && fullList) {
                            sorting = true
                            drag.cancel()
                        }
                    }
                }
            }
            if (!fullList || sorting) item {
                Text(if (!fullList) "清空搜索并切回「全部」即可排序。" else "长按手柄拖动或点箭头排序，自动保存。",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!state.loaded || busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (error.isNotBlank() || state.error.isNotBlank()) item {
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                    Text(error.ifBlank { state.error },
                        Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (state.warning.isNotBlank()) item {
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card)) {
                    Text(state.warning,
                        Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (state.loaded && entries.isEmpty()) item {
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    InlineEmptyState(
                        if (state.entries.isEmpty()) "还没有站源" else "没有匹配的站源",
                        if (state.entries.isEmpty()) "点右上角添加，可导入本地脚本或 HTTP 站源。"
                        else "换个关键词，或清空搜索看看全部站源。",
                        icon = dev.yingzhou.app.ui.appGlyph("source"),
                        actionLabel = if (state.entries.isEmpty()) "添加站源" else "查看全部",
                        onAction = if (state.entries.isEmpty()) ({ adding = true })
                            else ({ query = ""; filter = 0 }),
                    )
                }
            }
            items(entries, key = { it.id }) { record ->
                val dragging = drag.id == record.id
                val selected = record.id == state.selectedId
                val showHandles = sorting && fullList
                var handleTop by remember(record.id) { mutableFloatStateOf(0f) }
                Column(Modifier.fillMaxWidth().zIndex(if (dragging) 1f else 0f).graphicsLayer {
                    translationY = if (dragging) drag.translation(listState.layoutInfo) else 0f
                }.background(if (dragging) MaterialTheme.colorScheme.surface else Color.Transparent)) {
                    Row(Modifier.fillMaxWidth().clickable(enabled = canEdit && !showHandles,
                        onClickLabel = "选择 ${record.name}") { vm.select(record.id, onSelected) }
                        .padding(start = if (showHandles) 4.dp else 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (showHandles) Box(Modifier.size(48.dp)
                            .onGloballyPositioned { handleTop = it.positionInRoot().y }
                            .semantics { contentDescription = "长按拖动 ${record.name}" }
                            .pointerInput(record.id, canSort) {
                                if (canSort) detectDragGesturesAfterLongPress(
                                    onDragStart = { point ->
                                        if (latestCanSort) drag.start(record.id, latestState.entries,
                                            listState.layoutInfo, handleTop - listTop + point.y - listState.layoutInfo.beforeContentPadding)
                                    },
                                    onDragEnd = { finishDrag() },
                                    onDragCancel = { drag.cancel() },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        drag.pointerY += amount.y
                                        drag.hitTest(listState.layoutInfo)
                                    })
                            }, contentAlignment = Alignment.Center) {
                            Icon(dev.yingzhou.app.ui.appGlyph("drag"), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        val index = if (showHandles) state.entries.indexOfFirst { it.id == record.id } else -1
                        val isHttp = record.kind == LocalSourceKind.HTTP
                        SourceSummary(
                            name = dev.yingzhou.app.data.FriendlySourceName.of(record.name), selected = selected,
                            icon = when {
                                showHandles -> null
                                isHttp -> dev.yingzhou.app.ui.appGlyph("globe")
                                else -> dev.yingzhou.app.ui.appGlyph("code")
                            },
                            subtitle = if (showHandles) "${index + 1} / ${state.entries.size}" else
                                if (isHttp) "HTTP 接口" else customKindLabel(record),
                            detail = if (record.kind == LocalSourceKind.JS) "经典 drpy 规则可运行" else null,
                        )
                        if (showHandles) {
                            MediaAction(dev.yingzhou.app.ui.appGlyph("collapse"), "上移 ${record.name}",
                                canSort && drag.id == null && index > 0) {
                                vm.reorder(state.entries.map { it.id }.toMutableList().apply {
                                    add(index - 1, removeAt(index))
                                })
                            }
                            MediaAction(dev.yingzhou.app.ui.appGlyph("expand"), "下移 ${record.name}",
                                canSort && drag.id == null && index in 0 until state.entries.lastIndex) {
                                vm.reorder(state.entries.map { it.id }.toMutableList().apply {
                                    add(index + 1, removeAt(index))
                                })
                            }
                        } else {
                            SourceOverflow(record.name, canEdit) { dismiss ->
                                SourceMenuAction("编辑", dev.yingzhou.app.ui.appGlyph("edit")) {
                                    dismiss()
                                    vm.error.value = ""
                                    editing = record
                                }
                                SourceMenuAction("克隆", dev.yingzhou.app.ui.appGlyph("copy")) { dismiss(); cloning = record }
                                SourceMenuAction("删除", dev.yingzhou.app.ui.appGlyph("delete"), destructive = true) { dismiss(); deleting = record }
                            }
                        }
                    }
                    MediaDivider(Modifier.padding(start = 46.dp, end = dev.yingzhou.app.ui.YzSpace.page))
                }
            }
        }
        }
    }
    if (adding || editing != null) CustomSourceEditor(editing, vm, dismiss = { adding = false; editing = null })
    deleting?.let { record -> dev.yingzhou.app.ui.YzConfirmDialog(
        title = "删除这个站源？",
        body = "将从列表移除「${dev.yingzhou.app.data.FriendlySourceName.of(record.name)}」。${if (record.id == state.selectedId) "当前选择会清空，请重新选择站源。" else ""}脚本保留供后台播放与历史使用，不会再次自动导入。",
        confirmLabel = "确认删除", destructive = true,
        confirmEnabled = !busy, cancelEnabled = !busy || busyEscape,
        dismissible = !busy || busyEscape,
        extraContent = { if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint() },
        onConfirm = { vm.remove(record.id) { deleting = null } },
        onDismiss = { if (!busy || busyEscape) deleting = null }) }
    if (rename) CustomNameDialog("接口名称", state.groupName, busy, busyEscape, error,
        { rename = false }) { vm.rename(it) { rename = false } }
    cloning?.let { record -> CustomNameDialog("克隆为新站源", record.name + " 副本", busy, busyEscape, error,
        { cloning = null }) { vm.clone(record.id, it) { cloning = null } } }
}

/** Keeps a local preview; source ids, not header/error-dependent LazyColumn indexes, identify records. */
private class CustomSourceDragState {
    var id by mutableStateOf<String?>(null)
    var ids by mutableStateOf<List<String>>(emptyList())
    var pointerY by mutableFloatStateOf(0f)
    var originalEntries: List<LocalSource> = emptyList()
    private var grabOffset = 0f

    fun start(sourceId: String, entries: List<LocalSource>, info: LazyListLayoutInfo, y: Float) {
        val item = info.visibleItemsInfo.firstOrNull { it.key == sourceId } ?: return
        originalEntries = entries.toList()
        ids = entries.map { it.id }
        pointerY = y
        grabOffset = y - item.offset
        id = sourceId
    }
    fun translation(info: LazyListLayoutInfo): Float {
        val item = info.visibleItemsInfo.firstOrNull { it.key == id } ?: return 0f
        return pointerY - grabOffset - item.offset
    }
    fun hitTest(info: LazyListLayoutInfo) {
        val sourceId = id ?: return
        if (info.viewportEndOffset <= info.viewportStartOffset) return
        val y = pointerY.coerceIn(info.viewportStartOffset.toFloat(), info.viewportEndOffset - 1f)
        // Actual measured item offsets/indexes include variable-height rows and all list headers.
        val hit = info.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size } ?: return
        val hitId = hit.key as? String ?: return
        val from = ids.indexOf(sourceId)
        val to = ids.indexOf(hitId)
        if (from < 0 || to < 0 || from == to) return
        val middle = hit.offset + hit.size / 2f
        if ((to > from && y >= middle) || (to < from && y <= middle)) {
            ids = ids.toMutableList().apply { add(to, removeAt(from)) }
        }
    }
    fun cancel() { id = null; ids = emptyList(); originalEntries = emptyList() }
}

internal fun customKindLabel(source: LocalSource): String = when (source.kind) {
    LocalSourceKind.PYTHON -> "Python · 本地脚本"
    LocalSourceKind.JS -> "JavaScript · 本地脚本"
    LocalSourceKind.HTTP -> if (source.httpKind == dev.yingzhou.app.subscription.AdapterKind.T4) "HTTP 接口" else "HTTP 接口"
}

@Composable
private fun CustomNameDialog(title: String, initial: String, busy: Boolean, busyEscape: Boolean, error: String,
    dismiss: () -> Unit, save: (String) -> Unit) {
    var name by remember(initial) { mutableStateOf(initial) }
    dev.yingzhou.app.ui.YzConfirmDialog(
        title = title, body = "",
        confirmLabel = "保存",
        confirmEnabled = !busy && name.isNotBlank(),
        cancelEnabled = !busy || busyEscape,
        dismissible = !busy || busyEscape,
        onConfirm = { save(name) },
        onDismiss = { if (!busy || busyEscape) dismiss() },
        extraContent = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("名称") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                if (title.startsWith("克隆")) Text("创建独立副本，原站源不会改变。", style = MaterialTheme.typography.bodySmall)
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        })
}
