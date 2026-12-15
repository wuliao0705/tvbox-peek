package dev.yingzhou.app.ui.reader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.LocalSource
import dev.yingzhou.app.data.LocalSourceDraft
import dev.yingzhou.app.reader.legado.ImportRecord
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.parseReadingJson
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun rememberReadingSourceActions(vm: ReadingHubViewModel, entries: List<LocalSource>,
    task: (suspend () -> Unit) -> Unit, discover: (SearchSource) -> Unit, interfaces: () -> Unit,
    notify: (String) -> Unit): (SearchSource, Boolean, Boolean) -> Unit {
    val context = LocalContext.current.applicationContext
    val store = AppGraph.content.local
    var menu by remember { mutableStateOf<SearchSource?>(null) }
    var enabled by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SearchSource?>(null) }
    var deleting by remember { mutableStateOf<SearchSource?>(null) }
    var record by remember { mutableStateOf<ImportRecord?>(null) }
    var exportId by rememberSaveable { mutableStateOf("") }
    fun local(source: SearchSource) = entries.firstOrNull { "py:${it.path}" == source.id || it.id == source.id }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val id = exportId
        exportId = ""
        if (uri != null && id.isNotBlank()) task {
            withContext(Dispatchers.IO) {
                val data = if (id.startsWith("legado:")) LegadoStore.read(id).byteInputStream()
                else File(store.state.value.entries.firstOrNull { it.id == id }?.path ?: error("脚本已移除")).inputStream()
                data.use { input ->
                    context.contentResolver.openOutputStream(uri, "wt")?.use { input.copyTo(it) } ?: error("无法写入导出文件")
                }
            }
            notify("已导出书源")
        }
    }
    fun edit(source: SearchSource) {
        if (source.snapshot.kind == "LEGADO") task {
            record = withContext(Dispatchers.IO) { parseReadingJson(LegadoStore.read(source.id)).rows.single() }
            editing = record?.source
        } else {
            record = null
            editing = source
        }
    }
    menu?.let { source ->
        val python = local(source)
        val json = source.snapshot.kind == "LEGADO"
        AlertDialog(onDismissRequest = { menu = null }, title = { Text(source.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(enabled = enabled, onClick = { menu = null; discover(source) }) {
                    Text(if (enabled) "打开发现" else "已停用，请先启用书源")
                }
                if (json || python != null) {
                    TextButton(onClick = { menu = null; edit(source) }) { Text(if (json) "查看 / 编辑书源" else "编辑名称") }
                    TextButton(onClick = {
                        menu = null
                        exportId = if (json) source.id else python!!.id
                        val name = source.name.replace('/', '_').replace('\\', '_').take(60)
                        try { exporter.launch(name + if (json) ".json" else ".py") }
                        catch (_: android.content.ActivityNotFoundException) { notify("没有可用的文件选择器") }
                    }) { Text(if (json) "导出完整 JSON" else "导出 Python") }
                    TextButton(onClick = { menu = null; deleting = source }) { Text("删除书源", color = MaterialTheme.colorScheme.error) }
                } else TextButton(onClick = { menu = null; interfaces() }) { Text("管理所属订阅") }
            } }, confirmButton = { TextButton(onClick = { menu = null }) { Text("关闭") } })
    }
    editing?.let { source ->
        ReadingSourceEditor(source, record, dismiss = { editing = null; record = null }) { name, group -> task {
            if (source.snapshot.kind == "LEGADO") LegadoStore.edit(source, name, group)
            else {
                val old = local(source) ?: error("书源已移除")
                store.update(old.id, LocalSourceDraft(name, old.kind, old.url, old.sourceKey, old.extString, old.headerJSON, old.httpKind))
                vm.refreshSources()
            }
            editing = null
            record = null
        } }
    }
    deleting?.let { source ->
        val json = source.snapshot.kind == "LEGADO"
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除这个书源？") },
            text = { Text("将移除「${source.name}」。书架和阅读记录会保留。" +
                if (json) "如需保留规则，请先导出 JSON。" else "不会删除原脚本。") },
            confirmButton = { TextButton(onClick = { task {
                if (json) LegadoStore.delete(source)
                else { store.remove(local(source)?.id ?: error("书源已移除")); vm.refreshSources() }
                deleting = null
            } }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
    return { source, direct, active -> if (direct) edit(source) else { menu = source; enabled = active } }
}
