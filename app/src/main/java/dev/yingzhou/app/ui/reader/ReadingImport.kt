package dev.yingzhou.app.ui.reader

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.reader.ReadingSourceClassifier
import dev.yingzhou.app.reader.legado.*
import dev.yingzhou.app.ui.player.SearchSource
import kotlinx.coroutines.*
import java.util.UUID
import dev.yingzhou.app.data.getStringSafe

enum class ReadingImportKind(val label: String) { File("本地导入"), Url("网络导入"), Paste("粘贴文本") }

internal class ReadingImportPreview(val batch: ImportBatch, val existing: Map<String, SearchSource>)

/** A document provider is opened once. Only a confirmed local .py can enter the Python store. */
@Composable
internal fun rememberReadingImport(vm: ReadingHubViewModel, notify: (String) -> Unit): (ReadingImportKind) -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val local = AppGraph.content.local
    val prefs = remember { context.getSharedPreferences("reading_import_v1", Context.MODE_PRIVATE) }
    var history by remember { mutableStateOf(prefs.getStringSafe("urls", "").orEmpty().lines().filter { it.isNotBlank() }.take(12)) }
    fun saveHistory(urls: List<String>) {
        history = urls.distinct().take(12)
        prefs.edit().putString("urls", history.joinToString("\n")).apply()
    }
    var prompt by remember { mutableStateOf<ReadingImportKind?>(null) }
    var preview by remember { mutableStateOf<ReadingImportPreview?>(null) }
    var python by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var pendingUrl by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun task(commit: Boolean = false, block: suspend () -> Unit) {
        if (job != null) return
        saving = commit
        job = scope.launch(start = CoroutineStart.LAZY) {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { notify(when (e) {
                is SecurityException -> "无法访问所选文件，请重新授权"
                is ImportArchiveException, is IllegalArgumentException, is IllegalStateException -> e.message ?: "书源格式错误"
                else -> "无法读写书源，请检查文件、编码及剩余空间"
            }) }
            finally { job = null; saving = false }
        }
        job?.start()
    }
    suspend fun parse(text: String): ReadingImportPreview = withContext(Dispatchers.IO) {
        ReadingImportPreview(parseReadingJson(text), LegadoStore.entries())
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) task {
            val (name, data) = withContext(Dispatchers.IO) {
                val name = local.displayName(uri).ifBlank { uri.lastPathSegment.orEmpty() }
                val py = name.endsWith(".py", true)
                val bytes = context.contentResolver.openInputStream(uri)?.use { readImportBytes(it, py) }
                    ?: error("读取文件失败，请重新选择")
                if (py) require(ReadingSourceClassifier.classify(name, name, bytes.toString(Charsets.UTF_8)) == ReadingSourceClassifier.Group.NOVEL) {
                    "请选择纯小说 .py 源；聚合、视频与图集源请从接口管理导入。"
                }
                name to bytes
            }
            if (name.endsWith(".py", true)) python = name.dropLast(3).take(120) to data
            else preview = parse(withContext(Dispatchers.IO) { data.importText() })
        }
    }
    prompt?.let { mode -> ReadingImportInput(mode, history, { url -> saveHistory(history - url) },
        dismiss = { prompt = null }, submit = { text -> task {
            val url = if (mode == ReadingImportKind.Url) text.trim() else ""
            val body = if (mode == ReadingImportKind.Url) withContext(Dispatchers.IO) { ReadingImportNetwork.download(url) } else text
            val result = parse(body)
            pendingUrl = url
            preview = result
            prompt = null
        } }) }
    preview?.let { data -> ReadingImportSelection(data, dismiss = { preview = null; pendingUrl = "" },
        confirm = { selected, group, keep -> task(true) {
            val rows = data.batch.rows.filter { it.source.id in selected }
            LegadoStore.merge(rows, group, keep)
            preview = null
            if (pendingUrl.isNotEmpty()) saveHistory(listOf(pendingUrl) + history)
            pendingUrl = ""
            val updated = rows.count { it.source.id in data.existing }
            notify("已新增 ${rows.size - updated} 个书源，覆盖 $updated 个同址书源。首页选择不变。")
        } }) }
    python?.let { (name, bytes) ->
        val delivery = remember(bytes) { "shared_${UUID.randomUUID()}_0" }
        AlertDialog(onDismissRequest = { python = null }, title = { Text("导入 Python 书源") },
            text = { Text("$name.py\n\n脚本在使用时会执行，请仅导入可信文件。不会更改首页选择。") },
            confirmButton = { Button(onClick = { task(true) {
                local.importSharedPython({ bytes.inputStream() }, name, delivery)
                python = null
                vm.refreshSources()
                notify("已导入 Python 书源")
            } }) { Text("确认导入") } },
            dismissButton = { TextButton(onClick = { python = null }) { Text("取消") } })
    }
    val savingEscape = dev.yingzhou.app.ui.rememberBusyEscape(saving && job != null)
    job?.let { running ->
        AlertDialog(onDismissRequest = { if (!saving || savingEscape) running.cancel() },
            title = { Text(if (saving) "正在保存" else "正在读取书源") }, text = {
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator()
                    if (savingEscape) Text("已等待超过 30 秒，可取消等待；保存可能仍在后台继续或已部分完成，结果以书源列表为准。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { if (!saving || savingEscape) TextButton(onClick = { running.cancel() }) { Text("取消") } })
    }
    return { kind ->
        if (kind == ReadingImportKind.File) {
            try { picker.launch(arrayOf("*/*")) }
            catch (_: android.content.ActivityNotFoundException) { notify("没有可用的文件选择器，请改用粘贴文本") }
        } else prompt = kind
    }
}
