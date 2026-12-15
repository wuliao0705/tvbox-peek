package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.reader.ReadingSourcePreferences
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReadingSourcesScreen(vm: ReadingHubViewModel, preferences: ReadingSourcePreferences,
    onExit: () -> Unit, onInterfaces: () -> Unit, onDiscover: (SearchSource) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val state by vm.state.collectAsState()
    val settings by preferences.state.collectAsState()
    val local by AppGraph.content.local.state.collectAsState()
    var query by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var sorting by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message?.take(240) ?: "书源操作失败，请重试" }
            finally { busy = false }
        }
    }
    val all = remember(state.sources, settings.order) {
        val order = settings.order.withIndex().associate { it.value to it.index }
        state.sources.sortedBy { order[it.id] ?: Int.MAX_VALUE }
    }
    val shown = remember(all, query) { all.filter { query.isBlank() || it.name.contains(query.trim(), true) ||
        it.groupName.contains(query.trim(), true) || (it.snapshot.kind == "LEGADO" && "JSON".contains(query.trim(), true)) ||
        it.snapshot.kind.contains(query.trim(), true) } }
    val importer = rememberReadingImport(vm) { message = it }
    val actions = rememberReadingSourceActions(vm, local.entries, ::task, onDiscover, onInterfaces) { message = it }
    LaunchedEffect(Unit) {
        try { LegadoStore.entries() } catch (e: java.io.IOException) { message = e.message.orEmpty() }
    }
    Scaffold(containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0, 0, 0, 0), topBar = {
        TopAppBar(colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            title = { Text("书源管理", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
            actions = {
                IconButton(onClick = { sorting = !sorting; query = "" }) {
                    Icon(dev.yingzhou.app.ui.appGlyph("sort"), "书源排序", tint = if (sorting) colors.primary else colors.onSurface)
                }
                Box {
                    IconButton(enabled = !busy, onClick = { adding = true }) { Icon(dev.yingzhou.app.ui.appGlyph("add"), "添加书源") }
                    SourceImportMenu(adding, { adding = false }, importer)
                }
                Box {
                    IconButton(enabled = !busy, onClick = { more = true }) { Icon(dev.yingzhou.app.ui.appGlyph("more"), "更多") }
                    SourceImportMenu(more, { more = false }, importer, onInterfaces)
                }
            })
    }) { padding -> Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 14.dp)) {
        if (!sorting) SourceSearchField(query) { query = it.take(128) }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${shown.size} 个书源 · ${all.count { it.id !in settings.disabled }} 个启用", Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            if (sorting) TextButton(onClick = { sorting = false }) { Text("完成排序") }
            else TextButton(enabled = !busy, onClick = { adding = true }) {
                Icon(dev.yingzhou.app.ui.appGlyph("add"), null, Modifier.size(18.dp)); Text("导入书源")
            }
        }
        if (busy || !state.loaded) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (all.isEmpty() && state.loaded) item { EmptyReadingSources(importer) }
            if (shown.isEmpty() && all.isNotEmpty()) item { Text("没有匹配的书源", Modifier.padding(24.dp)) }
            itemsIndexed(shown, key = { _, row -> row.id }) { index, row ->
                val enabled = row.id !in settings.disabled
                val editable = row.snapshot.kind == "LEGADO" || row.groupId == "local"
                SourcePaperRow(row, enabled, editable, !busy, sorting, index, shown.lastIndex,
                    open = { actions(row, false, enabled) }, edit = { actions(row, true, enabled) },
                    move = { step -> task { preferences.move(row.id, step, all.map { it.id }) } },
                    toggle = { turnOn -> task { preferences.enabled(row.id, turnOn) } })
            }
        }
    } }
    if (message.isNotBlank()) AlertDialog(onDismissRequest = { message = "" }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { message = "" }) { Text("确定") } })
}

@Composable
private fun SourceSearchField(query: String, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.surface.copy(.73f), contentColor = colors.onSurface) {
        BasicTextField(query, onChange, Modifier.fillMaxWidth(), singleLine = true,
            cursorBrush = SolidColor(colors.primary), textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface)) { field ->
            Row(Modifier.heightIn(min = 46.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(dev.yingzhou.app.ui.appGlyph("search"), null, Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (query.isEmpty()) Text("搜索书源或分组", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    field()
                }
                if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "清空搜索") }
            }
        }
    }
}

@Composable
private fun SourceImportMenu(open: Boolean, dismiss: () -> Unit, select: (ReadingImportKind) -> Unit,
    interfaces: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    DropdownMenu(open, dismiss, shape = RoundedCornerShape(22.dp), containerColor = colors.surface,
        border = BorderStroke(1.dp, colors.primary.copy(.45f))) {
        ReadingImportKind.entries.forEach { kind ->
            DropdownMenuItem(text = { Text(kind.label) }, leadingIcon = { SourceImportIcon(kind) },
                onClick = { dismiss(); select(kind) })
        }
        if (interfaces != null) {
            HorizontalDivider(color = colors.outlineVariant.copy(.45f))
            DropdownMenuItem(text = { Text("接口管理") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("settings"), null) },
                onClick = { dismiss(); interfaces() })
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
    Surface(shape = RoundedCornerShape(28.dp), color = colors.surface.copy(.72f), contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(.85f))) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("还没有书源", style = MaterialTheme.typography.titleMedium)
            Text("从手机选择 .json、.txt 或小说 .py 文件，也可以用网址或粘贴 JSON 导入。",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            ReadingImportKind.entries.forEach { kind ->
                val primary = kind == ReadingImportKind.File
                Button(onClick = { select(kind) }, Modifier.fillMaxWidth().heightIn(min = 46.dp),
                    colors = if (primary) ButtonDefaults.buttonColors() else ButtonDefaults.buttonColors(
                        containerColor = colors.primary.copy(.095f), contentColor = colors.primary)) {
                    SourceImportIcon(kind); Spacer(Modifier.width(10.dp)); Text(kind.label)
                }
            }
        }
    }
}

@Composable
private fun SourcePaperRow(row: SearchSource, enabled: Boolean, editable: Boolean, active: Boolean,
    sorting: Boolean, index: Int, last: Int, open: () -> Unit, edit: () -> Unit,
    move: (Int) -> Unit, toggle: (Boolean) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = when (row.snapshot.kind) { "LEGADO" -> "JSON"; "PYTHON" -> "Python"; else -> row.snapshot.kind }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(6.dp), color = dev.yingzhou.app.ui.appearance.pageAppearanceColor(dense = true, surface = colors.surface),
        contentColor = colors.onSurface) {
        Row(Modifier.heightIn(min = 64.dp).padding(start = 12.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(enabled = active, onClick = open).padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (sorting) dev.yingzhou.app.ui.appGlyph("drag") else dev.yingzhou.app.ui.appGlyph("book"), null, Modifier.size(22.dp), tint = colors.primary)
                Column(Modifier.weight(1f).padding(horizontal = 7.dp)) {
                    Text(row.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
                    Text("$type · ${row.groupName}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
            if (sorting) {
                IconButton(onClick = { move(-1) }, enabled = active && index > 0) { Icon(dev.yingzhou.app.ui.appGlyph("collapse"), "上移") }
                IconButton(onClick = { move(1) }, enabled = active && index < last) { Icon(dev.yingzhou.app.ui.appGlyph("expand"), "下移") }
            } else {
                Switch(enabled, toggle, enabled = active)
                if (editable) IconButton(onClick = edit, enabled = active, modifier = Modifier.width(48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("edit"), "编辑书源", Modifier.size(22.dp))
                }
                IconButton(onClick = open, enabled = active, modifier = Modifier.width(48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("more"), "管理书源", Modifier.size(20.dp))
                }
            }
        }
    }
}
