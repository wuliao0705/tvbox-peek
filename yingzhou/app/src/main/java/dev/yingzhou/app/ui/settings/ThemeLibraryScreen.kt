package dev.yingzhou.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.themes.LibraryTheme
import dev.yingzhou.app.themes.ThemeDraft
import dev.yingzhou.app.themes.ThemeLibrary
import dev.yingzhou.app.ui.home.HomeThemeStore
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.home.HomeViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// Pair contrasting covers. Reserve one slot per bundled id: explicit imports may share ids.
private val studioIds = listOf("yingzhou.mist-white", "yingzhou.disc-shelf", "yingzhou.midnight",
    "yingzhou.celadon-study", "yingzhou.neon-market", "yingzhou.paper-cinema", "yingzhou.deepsea-radio",
    "yingzhou.crimson-premiere", "yingzhou.peach-mist")

@Composable
internal fun ThemeLibraryScreen(nav: StudioNav, homeVm: HomeViewModel) {
    val context = LocalContext.current
    val library = remember(context) { ThemeLibrary.get(context) }
    val state by library.state.collectAsState()
    val layout by remember(context) { HomeThemeStore.get(context) }.state.collectAsState()
    val current = state.themes.firstOrNull { it.key == state.active }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val focus = LocalFocusManager.current
    val grid = rememberLazyGridState()
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var sort by rememberSaveable { mutableIntStateOf(0) } // 0 推荐 1 名称 2 我的优先 3 当前优先
    var busy by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var previewKey by rememberSaveable { mutableStateOf<String?>(null) }
    var startWithSource by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<LibraryTheme?>(null) }
    var stopping by remember { mutableStateOf(false) }
    var exportKey by rememberSaveable { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    var loadFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var makerDraft by remember { mutableStateOf<ThemeDraft?>(null) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val ready = state.loaded && !busy && !loading
    fun showPreview(item: LibraryTheme, source: Boolean) {
        focus.clearFocus()
        startWithSource = source
        previewKey = item.key
    }
    fun action(success: String?, block: suspend () -> Unit) {
        if (busy) return
        focus.clearFocus()
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = dev.yingzhou.app.diagnostics.HumanError.describe(e, "操作未完成")
                return@launch
            } finally {
                busy = false
            }
            if (success != null) {
                snack.currentSnackbarData?.dismiss()
                snack.showSnackbar(success)
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) action(null) {
            val imported = library.importUri(uri)
            query = ""
            filter = 2
            showPreview(imported, false)
            grid.scrollToItem(0)
        }
    }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val key = exportKey
        if (uri != null) action("主题文件已导出") {
            if (key == null) library.exportCurrent(uri) else library.export(key, uri)
        }
    }
    fun export(item: LibraryTheme?) {
        exportKey = item?.key
        exporter.launch(item?.manifest?.let {
            dev.yingzhou.app.themes.ThemeEcosystem.exportFileName(it)
        } ?: "我的映舟主题.yzpack")
    }
    val openPicker = { picker.launch(arrayOf("*/*")) }
    LaunchedEffect(library, retry) {
        loading = true
        loadFailed = false
        try {
            if (retry > 0 && !state.loaded) library.retryRecovery()
            if (library.installBuiltins() > 0) loadFailed = true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        } finally { loading = false }
    }
    val builtins = remember(state.themes) {
        studioIds.mapNotNull { id -> state.themes.firstOrNull { it.manifest.id == id } }
    }
    val mine = remember(state.themes, builtins) { state.themes.filterNot { it in builtins } }
    val visible = remember(builtins, mine, query, filter, sort, state.active) {
        val items = when (filter) { 1 -> builtins; 2 -> mine; else -> builtins + mine }
        val keyword = query.trim()
        val matched = if (keyword.isEmpty()) items else items.filter { item ->
            with(item.manifest) {
                listOf(name, id, author, description).any { it.contains(keyword, ignoreCase = true) }
            }
        }
        // 功能设计升级（37H）：排序只换展示顺序，不动主题数据与当前应用。
        when (sort) {
            1 -> matched.sortedBy { it.manifest.name }
            2 -> matched.sortedBy { it in builtins }
            3 -> matched.sortedBy { it.key != state.active }
            else -> matched
        }
    }
    StudioFrame(nav, snack, busy, actions = {
        TextButton(onClick = openPicker, enabled = ready,
            modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("add"), null, Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text("导入", fontSize = 14.sp)
        }
        Box {
            IconButton(onClick = { menu = true }, enabled = ready) {
                Icon(dev.yingzhou.app.ui.appGlyph("more"), "主题管理")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("制作新主题") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("palette"), null) },
                    onClick = { menu = false; makerDraft = ThemeDraft(
                        id = ThemeDraft.suggestedId("", (System.currentTimeMillis() % 100000).toInt())) })
                DropdownMenuItem(text = { Text("粘贴 JSON 导入") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("copy"), null) },
                    onClick = { menu = false; action(null) {
                        val imported = library.importText(clipboard.getText()?.text.orEmpty())
                        query = ""; filter = 2; showPreview(imported, false); grid.scrollToItem(0)
                    } })
                DropdownMenuItem(text = { Text("导入示例主题") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("palette"), null) },
                    onClick = { menu = false; action(null) {
                        val imported = library.importText(
                            dev.yingzhou.app.themes.ThemeEcosystem.exampleJson())
                        query = ""; filter = 2; showPreview(imported, false); grid.scrollToItem(0)
                    } })
                DropdownMenuItem(text = { Text("校验剪贴板主题") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("shield"), null) },
                    onClick = { menu = false
                        val text = clipboard.getText()?.text.orEmpty()
                        error = if (text.isBlank()) "剪贴板是空的，先复制主题 JSON 再校验。"
                        else dev.yingzhou.app.themes.ThemeEcosystem
                            .preflight(text.toByteArray(Charsets.UTF_8)).summary()
                    })
                DropdownMenuItem(text = { Text("复制当前配置 JSON") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("copy"), null) },
                    onClick = { menu = false; action(null) {
                        if (current?.manifest?.wallpaper != null) error =
                            "当前主题带壁纸图片，复制 JSON 带不走图片；请用「导出当前配置」导出 .yzpack 文件。"
                        else {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(
                                library.exportCurrentJson()))
                            snack.currentSnackbarData?.dismiss()
                            snack.showSnackbar("当前配置 JSON 已复制")
                        }
                    } })
                DropdownMenuItem(text = { Text("导出当前配置") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("upload"), null) },
                    onClick = { menu = false; export(null) })
                DropdownMenuItem(text = { Text("撤销上次应用或停用") },
                    leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("undo"), null) },
                    onClick = { menu = false; action("已恢复上次主题、配色与首页布局") { library.undoApply() } })
            }
        }
    }) {
        LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 160.dp), state = grid, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (loading || busy) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(if (loading) "正在载入主题库…" else "正在处理主题，请勿重复操作…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (loadFailed) StudioPanel {
                        TextButton(onClick = { retry++ }) { Text("未能载入全部主题，点此重试") }
                    }
                    if (state.loaded) StudioCurrent(current, enabled = ready, onStop = { stopping = true })
                    StudioNote("这里管整套主题的预览、套用、导入与管理；只想切日夜或强调色，" +
                        "回上一级「主题与日夜」组一拨即变，不用进主题库。")
                    if (state.corruptCount > 0) StudioNote(
                        "有 ${state.corruptCount} 个已存主题文件损坏，已跳过显示（文件未删除）；" +
                            "重新导入同名主题即可恢复。")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { makerDraft = ThemeDraft(
                            id = ThemeDraft.suggestedId("", (System.currentTimeMillis() % 100000).toInt())) },
                            enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(dev.yingzhou.app.ui.appGlyph("palette"), null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("制作新主题", fontSize = 14.sp)
                        }
                        OutlinedButton(onClick = { action(null) {
                            val imported = library.importText(clipboard.getText()?.text.orEmpty())
                            query = ""; filter = 2; showPreview(imported, false); grid.scrollToItem(0)
                        } }, enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text("粘贴 JSON 导入", fontSize = 14.sp)
                        }
                    }
                    StudioSearch(query, onQuery = { query = it },
                        labels = listOf("全部 ${state.themes.size}", "内置 ${builtins.size}", "我的 ${mine.size}"),
                        selected = filter, onSelect = { focus.clearFocus(); filter = it })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text("排序", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf("推荐", "名称", "我的优先", "当前优先").forEachIndexed { index, label ->
                            dev.yingzhou.app.ui.YzChip(label, selected = sort == index,
                                onClick = { sort = index })
                        }
                    }
                    if (state.loaded && (query.isNotBlank() || filter != 0))
                        Text("显示 ${visible.size}/${state.themes.size} 个主题" +
                            (current?.let { " · 当前使用「${it.manifest.name}」" } ?: " · 当前为默认主题"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(visible, key = { it.key }) { entry ->
                val builtin = entry in builtins
                val active = entry.key == state.active
                StudioCoverCard(entry, builtin, active, ready,
                    preview = { showPreview(entry, false) }, source = { showPreview(entry, true) },
                    export = { export(entry) }, delete = { deleting = entry }, stop = { stopping = true },
                    edit = { makerDraft = ThemeDraft.fromManifest(entry.manifest).copyAsNew() })
            }
            if (visible.isEmpty() && ready) item(span = { GridItemSpan(maxLineSpan) }) {
                StudioPanel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (query.isNotBlank() || filter == 1) {
                            InlineEmptyState("没有匹配的主题",
                                if (filter == 1 && query.isBlank()) "内置主题暂未载入，可查看全部或稍后重试。"
                                else "换个关键词，或查看全部主题。",
                                icon = dev.yingzhou.app.ui.appGlyph("search"),
                                actionLabel = "查看全部",
                                onAction = { query = ""; filter = 0; focus.clearFocus() })
                        } else {
                            InlineEmptyState("从文件导入主题",
                                "支持 .yztheme 和 .yzpack，也可粘贴 JSON 或自己制作。导入只保存，预览后再决定是否应用。",
                                icon = dev.yingzhou.app.ui.appGlyph("folder"),
                                actionLabel = "选择文件", onAction = openPicker)
                        }
                    }
                }
            }
        }
    }
    state.themes.firstOrNull { it.key == previewKey }?.let { entry ->
        ThemePreviewDialog(entry, homeVm, onDismiss = { previewKey = null }, busy = busy,
            applied = current?.key == entry.key && layout == entry.manifest.home,
            startWithSource = startWithSource,
            onEdit = {
                makerDraft = ThemeDraft.fromManifest(entry.manifest).copyAsNew()
                previewKey = null
            },
            onApply = {
                action("已应用「${entry.manifest.name}」，全局配色与底栏已跟随") {
                    library.apply(entry.key)
                    previewKey = null
                }
            })
    }
    makerDraft?.let { initial ->
        ThemeMakerDialog(initial, homeVm, busy = busy, onDismiss = { makerDraft = null },
            onSave = { draft, apply ->
                action(if (apply) "已保存并套用「${draft.name.trim()}」" else "已保存到主题库「${draft.name.trim()}」") {
                    val saved = library.importText(draft.toJson())
                    if (apply) library.apply(saved.key)
                    makerDraft = null
                    query = ""; filter = 2; grid.scrollToItem(0)
                }
            })
    }
    if (stopping) AlertDialog(onDismissRequest = { stopping = false },
        title = { Text("停用当前主题？") },
        text = { Text("首页恢复默认布局，全局配色和底栏恢复默认。日夜模式保持不变；主题文件仍保留，可在菜单撤销。") },
        confirmButton = { TextButton(onClick = {
            stopping = false
            action("已停用主题") { library.deactivate() }
        }) { Text("停用主题", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { stopping = false }) { Text("取消") } })
    deleting?.let { entry ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除主题？") },
            text = { Text("将从主题库移除「${entry.manifest.name}」。无法撤销到这个主题，原始导入文件不受影响。") },
            confirmButton = { TextButton(onClick = {
                deleting = null
                action("已删除主题") { library.remove(entry.key) }
            }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("主题提示") },
            text = { Text(message) }, confirmButton = { TextButton(onClick = { error = null }) { Text("知道了") } })
    }
}
