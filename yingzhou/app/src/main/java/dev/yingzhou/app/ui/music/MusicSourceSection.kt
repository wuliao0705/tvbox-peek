package dev.yingzhou.app.ui.music

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.ImportedPlugin
import dev.yingzhou.app.music.MusicPluginKind
import dev.yingzhou.app.music.MusicRepository
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.appearance.ZoneGlassCard

// 作者：无聊
// 音乐专区音源管理：洛雪 / MusicFree 脚本粘贴、文件、链接导入；
// 启用/禁用、上下排序定优先序、删除、userVariables 填写（加密存）。

@Composable
fun MusicSourceSection(repository: MusicRepository, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = repository.store
    var plugins by remember { mutableStateOf(store.list()) }
    var scriptText by remember { mutableStateOf("") }
    var linkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            // .js 单文件直接导入；zip 压缩包解出全部 .js 逐条导入
            // （用户常收到一包多条音源）；rar 无法在 App 内解，提示先解压。
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val block = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(block); if (n < 0) break
                            if (out.size() + n > 16 * 1024 * 1024) return@use null
                            out.write(block, 0, n)
                        }
                        out.toByteArray()
                    }
                }.getOrNull()
            }
            when {
                bytes == null || bytes.isEmpty() -> onMessage(
                    "音源文件读取失败：文件为空或超过 16MB，请选 .js 音源文件或 zip 压缩包")
                dev.yingzhou.app.music.MusicArchiveImport.isRar(bytes) -> onMessage(
                    "这是 rar 压缩包，App 内解不了：请先解压出 .js 脚本，或把 .js 打成 zip 再导入")
                dev.yingzhou.app.music.MusicArchiveImport.isZip(bytes) -> {
                    // 解压+逐条解析导入都在 IO：旧版读完文件回主线程解 zip
                    // 并连导多条脚本，大包直接卡 UI 甚至 ANR。
                    val (entries, ok, fail) = withContext(Dispatchers.IO) {
                        val list = dev.yingzhou.app.music.MusicArchiveImport
                            .extractJsScripts(bytes)
                        val okList = ArrayList<String>()
                        val failList = ArrayList<String>()
                        list.forEach { entry ->
                            store.import(entry.script, entry.fileName)
                                .onSuccess { okList += it.meta.name }
                                .onFailure { failList += "${entry.fileName}：${it.message ?: "导入失败"}" }
                        }
                        Triple(list, okList, failList)
                    }
                    if (entries.isEmpty()) onMessage(
                        "zip 里没有 .js 音源脚本，请确认压缩包里装的是音源 .js 文件")
                    else {
                        plugins = store.list()
                        onMessage(buildString {
                            if (ok.isNotEmpty()) append("已导入 ${ok.size} 条音源：${ok.joinToString("、")}")
                            if (fail.isNotEmpty()) {
                                if (isNotEmpty()) append("；")
                                append("${fail.size} 条失败：${fail.take(3).joinToString("；")}")
                            }
                        })
                    }
                }
                else -> {
                    val script = bytes.toString(Charsets.UTF_8)
                    if (script.isBlank()) onMessage(
                        "音源文件读取失败：文件为空或不是文本脚本，请选 .js 音源文件")
                    else store.import(script, uri.lastPathSegment ?: "imported.js")
                        .onSuccess { onMessage("已导入音源 ${it.meta.name}"); plugins = store.list() }
                        .onFailure { onMessage(it.message ?: "导入失败") }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("音源管理", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("MusicFree 音源负责搜索/榜单/歌单/歌词/取链；洛雪音源只负责取链兜底。" +
            "只导入自己备好的脚本，只播公开免费内容。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (plugins.isEmpty()) {
            InlineEmptyState(
                "暂无音源脚本", "粘贴脚本，或从文件/链接导入后才能搜歌取链。",
                icon = dev.yingzhou.app.ui.appGlyph("code"),
            )
        }
        plugins.forEachIndexed { index, plugin ->
            MusicPluginRow(repository, plugin, index, plugins.lastIndex,
                onChanged = { plugins = store.list() }, onMessage = onMessage)
        }
        LxPresetPicker(store, onMessage) { plugins = store.list() }
        OutlinedTextField(scriptText, { scriptText = it }, label = { Text("粘贴音源脚本") },
            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                filePicker.launch(arrayOf("text/javascript", "application/javascript",
                    "text/plain", "*/*"))
            }, modifier = Modifier.weight(1f)) { Text("从文件导入") }
            OutlinedButton(onClick = {
                // 分享文字里抠链接；GitHub 网页链接自动换 raw 直链。
                val url = normalizeScriptUrl(linkText)
                if (url == null) { onMessage("请填音源脚本链接（https://….js）"); return@OutlinedButton }
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { PluginRuntime.httpGet(url) }
                    }
                    result.onSuccess { script ->
                        val imported = withContext(Dispatchers.IO) {
                            store.import(script, url.substringAfterLast('/')
                                .substringBefore('?').ifBlank { "link.js" }) }
                        imported.onSuccess {
                                onMessage("已导入音源 ${it.meta.name}")
                                plugins = store.list(); linkText = ""
                            }
                            .onFailure { onMessage(it.message ?: "导入失败") }
                    }.onFailure { onMessage("下载音源失败：${it.message ?: it.javaClass.simpleName}") }
                    busy = false
                }
            }, enabled = linkText.isNotBlank() && !busy,
                modifier = Modifier.weight(1f)) { Text(if (busy) "下载中…" else "从链接导入") }
        }
        OutlinedTextField(linkText, { linkText = it },
            label = { Text("音源脚本链接 https://….js") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            val pasted = scriptText
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    store.import(pasted, "pasted.js") }
                imported.onSuccess { onMessage("已导入音源 ${it.meta.name}"); plugins = store.list(); scriptText = "" }
                    .onFailure { onMessage(it.message ?: "导入失败") }
            }
        }, enabled = scriptText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
            Text("导入音源脚本")
        }
    }
}

@Composable
private fun MusicPluginRow(
    repository: MusicRepository,
    plugin: ImportedPlugin,
    index: Int,
    lastIndex: Int,
    onChanged: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val store = repository.store
    // 健康统计变更（检测/播放记账）即时刷新胶囊，不等重进页面。
    val libraryChanges by repository.library.changes.collectAsState()
    var showVariables by remember(plugin.id) { mutableStateOf(false) }
    var confirmDelete by remember(plugin.id) { mutableStateOf(false) }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("删除这个音源？") },
        text = { Text("将移除「${plugin.meta.name.ifBlank { "未命名音源" }}」及其填写的变量，删除后需重新导入。") },
        confirmButton = { TextButton(onClick = {
            confirmDelete = false; store.remove(plugin.id); onChanged()
        }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } })
    ZoneGlassCard {
        Column(Modifier.padding(YzSpace.page), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(plugin.meta.name.ifBlank { "未命名音源" },
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        (if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT) "洛雪 LX"
                        else "MusicFree") +
                            " · ${plugin.meta.author} ${plugin.meta.version}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val caps = plugin.meta.capabilities.joinToString(" / ")
                    if (caps.isNotBlank()) Text(caps,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // 10 条：平台收成一行胶囊，状态用实测健康替代写死文字。
                    val health = remember(plugin.id, libraryChanges) {
                        repository.library.sourceHealth(plugin.id) }
                    // 平台多时胶囊换行，不横向裁切。
                    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        dev.yingzhou.app.ui.YzChip(
                            dev.yingzhou.app.music.MusicSourceHealthRules.label(health),
                            selected = health != null && health.success > 0)
                        if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT) {
                            if (plugin.meta.searchTypes.isEmpty())
                                dev.yingzhou.app.ui.YzChip("平台运行时识别", selected = false)
                            plugin.meta.searchTypes.forEach { platform ->
                                dev.yingzhou.app.ui.YzChip(platform.uppercase(), selected = false)
                            }
                        }
                    }
                    Text(dev.yingzhou.app.music.MusicSourceHealthRules.detail(health),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { store.move(plugin.id, -1); onChanged() },
                    enabled = index > 0) {
                    dev.yingzhou.app.ui.SvgIcon("up", "上移", Modifier.size(20.dp)) }
                IconButton(onClick = { store.move(plugin.id, 1); onChanged() },
                    enabled = index < lastIndex) {
                    dev.yingzhou.app.ui.SvgIcon("down", "下移", Modifier.size(20.dp)) }
            }
            var testing by remember(plugin.id) { mutableStateOf(false) }
            val rowScope = rememberCoroutineScope()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.yingzhou.app.ui.YzChip(if (plugin.enabled) "启用" else "禁用",
                    selected = plugin.enabled, onClick = {
                        store.setEnabled(plugin.id, !plugin.enabled); onChanged()
                    })
                if (plugin.meta.userVariableKeys.isNotEmpty()) {
                    OutlinedButton(onClick = { showVariables = !showVariables }) {
                        Text("填写变量")
                    }
                }
                OutlinedButton(onClick = {
                    testing = true
                    rowScope.launch {
                        val result = repository.testPlugin(plugin)
                        testing = false
                        onMessage("${plugin.meta.name}：$result")
                        onChanged()
                    }
                }, enabled = !testing) { Text(if (testing) "检测中…" else "检测") }
                OutlinedButton(onClick = { confirmDelete = true }) {
                    Text("删除")
                }
            }
            if (showVariables) {
                val existing = remember(plugin.id) {
                    repository.library.userVariables(plugin.id)
                }
                val drafts = remember(plugin.id) {
                    mutableStateMapOf<String, String>().apply { putAll(existing) }
                }
                plugin.meta.userVariableKeys.forEach { key ->
                    OutlinedTextField(
                        value = drafts[key] ?: "",
                        onValueChange = { drafts[key] = it },
                        label = { Text(key) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth())
                }
                Button(onClick = {
                    repository.library.setUserVariables(plugin.id, drafts.toMap())
                    onMessage("变量已加密保存，下次调用音源生效")
                    showVariables = false
                }, modifier = Modifier.fillMaxWidth()) { Text("保存变量") }
            }
        }
    }
}

/** 链接导入归一：抠出首个 http(s) 链接，github.com/.../blob/... 换 raw 直链。 */
internal fun normalizeScriptUrl(input: String): String? {
    val url = Regex("""https?://[^\s"'<>]+""").find(input)?.value
        ?.trimEnd(')', ']', '}', ',', '。', '，', ';', '；', '、', '）', '】', '》', '」', '』', '”', '’', '！', '？') ?: return null
    val github = Regex("""^https://github\.com/([^/]+)/([^/]+)/blob/(.+)$""").find(url)
    if (github != null) {
        val (owner, repo, rest) = github.destructured
        return "https://raw.githubusercontent.com/$owner/$repo/$rest"
    }
    val gitee = Regex("""^https://gitee\.com/([^/]+)/([^/]+)/blob/(.+)$""").find(url)
    if (gitee != null) {
        val (owner, repo, rest) = gitee.destructured
        return "https://gitee.com/$owner/$repo/raw/$rest"
    }
    return url
}
