package dev.yingzhou.app.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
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
import dev.yingzhou.app.ui.YzSwitch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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
    // 导入方式分段（优化24）：粘贴/文件/链接一次只露一种，
    // 旧版三套控件纵向堆叠且链接按钮排在链接框上方，顺序反人类。
    var importMode by remember { mutableStateOf(0) }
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
    val enabledPlugins = plugins.filter { it.enabled }
    val musicFreeCount = enabledPlugins.count {
        it.meta.kind == MusicPluginKind.MUSICFREE }
    val lxCount = enabledPlugins.count {
        it.meta.kind == MusicPluginKind.LX_SCRIPT }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MusicBlockTitle("音源管理",
            if (plugins.isEmpty()) "未导入"
            else "已启用 ${enabledPlugins.size}/${plugins.size}")
        // 状态舱：启用构成一眼可见（真计数），取链/搜索分工说清。
        Box(Modifier.fillMaxWidth().musicGlassCard()
            .padding(horizontal = YzSpace.page, vertical = 12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape)
                        .background(if (enabledPlugins.isNotEmpty())
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error))
                    Text(when {
                            plugins.isEmpty() -> "还没有音源，导入后才能搜歌取链"
                            enabledPlugins.isEmpty() ->
                                "音源都在，但全部被禁用"
                            else -> "MusicFree $musicFreeCount 条 · " +
                                "洛雪 $lxCount 条已启用"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold)
                }
                Text("MusicFree 管搜索/榜单/歌词/取链，洛雪只兜底取链；" +
                    "排序越靠前越先试。只导入自己备好的脚本。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (plugins.isEmpty()) {
            InlineEmptyState(
                "暂无音源脚本", "从下方预置点选，或粘贴/文件/链接导入。",
                icon = dev.yingzhou.app.ui.appGlyph("code"),
            )
        }
        plugins.forEachIndexed { index, plugin ->
            MusicPluginRow(repository, plugin, index, plugins.lastIndex,
                onChanged = { plugins = store.list() }, onMessage = onMessage)
        }
        LxPresetPicker(store, onMessage) { plugins = store.list() }
        // 导入区：一张卡 + 三分段，一次只露一种方式。
        Column(
            Modifier.fillMaxWidth().musicGlassCard()
                .padding(horizontal = YzSpace.page, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("导入音源",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("粘贴脚本", "从文件", "从链接")
                    .forEachIndexed { index, label ->
                        MusicChip(label, selected = importMode == index,
                            onClick = { importMode = index })
                    }
            }
            when (importMode) {
                0 -> {
                    OutlinedTextField(scriptText, { scriptText = it },
                        label = { Text("粘贴音源脚本") },
                        placeholder = { Text("把 .js 脚本全文粘到这里") },
                        minLines = 3, maxLines = 6, shape = MusicBowControl,
                        modifier = Modifier.fillMaxWidth())
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        if (busy) "导入中…" else "导入音源脚本", onClick = {
                        val pasted = scriptText
                        busy = true
                        scope.launch {
                            val imported = withContext(Dispatchers.IO) {
                                store.import(pasted, "pasted.js") }
                            imported.onSuccess {
                                    onMessage("已导入音源 ${it.meta.name}")
                                    plugins = store.list(); scriptText = "" }
                                .onFailure {
                                    onMessage(it.message ?: "导入失败") }
                            busy = false
                        }
                    }, enabled = scriptText.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth())
                }
                1 -> {
                    Text("选手机里的 .js 音源文件；zip 压缩包会解出全部 " +
                        ".js 逐条导入，rar 请先解压。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    dev.yingzhou.app.ui.YzPrimaryButton("选择文件导入",
                        onClick = {
                            filePicker.launch(arrayOf("text/javascript",
                                "application/javascript", "text/plain",
                                "*/*"))
                        }, modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    OutlinedTextField(linkText, { linkText = it },
                        label = { Text("音源脚本链接 https://….js") },
                        placeholder = {
                            Text("分享文字也可，自动抠链接") },
                        singleLine = true, shape = MusicBowControl,
                        modifier = Modifier.fillMaxWidth())
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        if (busy) "下载中…" else "下载并导入", onClick = {
                        val url = normalizeScriptUrl(linkText)
                        if (url == null) {
                            onMessage("请填音源脚本链接（https://….js）")
                            return@YzPrimaryButton
                        }
                        busy = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { PluginRuntime.httpGet(url) }
                            }
                            result.onSuccess { script ->
                                val imported = withContext(Dispatchers.IO) {
                                    store.import(script,
                                        url.substringAfterLast('/')
                                            .substringBefore('?')
                                            .ifBlank { "link.js" }) }
                                imported.onSuccess {
                                        onMessage("已导入音源 ${it.meta.name}")
                                        plugins = store.list()
                                        linkText = "" }
                                    .onFailure {
                                        onMessage(it.message ?: "导入失败") }
                            }.onFailure {
                                onMessage("下载音源失败：" +
                                    (it.message
                                        ?: it.javaClass.simpleName)) }
                            busy = false
                        }
                    }, enabled = linkText.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth())
                }
            }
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
    val libraryChanges by repository.library.changes.collectAsStateWithLifecycle()
    var showVariables by remember(plugin.id) { mutableStateOf(false) }
    var confirmDelete by remember(plugin.id) { mutableStateOf(false) }
    if (confirmDelete) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "删除这个音源？",
        body = "将移除「${plugin.meta.name.ifBlank { "未命名音源" }}」及其填写的变量，删除后需重新导入。",
        confirmLabel = "删除", destructive = true,
        onConfirm = { confirmDelete = false; store.remove(plugin.id); onChanged() },
        onDismiss = { confirmDelete = false })
    // 优化24 插件卡：优先级编号 + 名称/类型 + 启用开关同行，
    // 健康/平台小标签，动作行收敛（检测/变量/排序/删除）。
    // 禁用态整卡降透明 + 「已禁用」标，状态不靠猜。
    Column(
        Modifier.fillMaxWidth().musicGlassCard()
            .then(if (plugin.enabled) Modifier.border(1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = .45f),
                MusicBowCard) else Modifier)
            .alpha(if (plugin.enabled) 1f else .68f)
            .padding(horizontal = YzSpace.page, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(34.dp).clip(MusicBowControl)
                .background(MaterialTheme.colorScheme.primary
                    .copy(alpha = .10f))
                .border(1.dp, MaterialTheme.colorScheme.primary
                    .copy(alpha = .45f), MusicBowControl),
                contentAlignment = Alignment.Center) {
                Text("${index + 1}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(plugin.meta.name.ifBlank { "未命名音源" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(
                        if (plugin.meta.kind ==
                                MusicPluginKind.LX_SCRIPT) "洛雪 LX"
                        else "MusicFree",
                        plugin.meta.author, plugin.meta.version,
                        if (plugin.enabled) "" else "已禁用",
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            YzSwitch(checked = plugin.enabled, onCheckedChange = {
                store.setEnabled(plugin.id, it); onChanged()
                onMessage(if (it) "已启用 ${plugin.meta.name}"
                    else "已禁用 ${plugin.meta.name}")
            })
        }
        val caps = plugin.meta.capabilities.joinToString(" / ")
        if (caps.isNotBlank()) Text("能力：$caps",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        // 健康状态用实测替代写死文字；平台多时标签换行不裁切。
        val health = remember(plugin.id, libraryChanges) {
            repository.library.sourceHealth(plugin.id) }
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MusicChip(
                dev.yingzhou.app.music.MusicSourceHealthRules
                    .label(health),
                selected = health != null && health.success > 0)
            if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT) {
                if (plugin.meta.searchTypes.isEmpty())
                    MusicChip("平台运行时识别", selected = false)
                plugin.meta.searchTypes.forEach { platform ->
                    MusicChip(platform.uppercase(), selected = false)
                }
            }
        }
        Text(dev.yingzhou.app.music.MusicSourceHealthRules.detail(health),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        var testing by remember(plugin.id) { mutableStateOf(false) }
        val rowScope = rememberCoroutineScope()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            MusicChip(if (testing) "检测中…" else "检测",
                selected = false, enabled = !testing, onClick = {
                    testing = true
                    rowScope.launch {
                        val result = repository.testPlugin(plugin)
                        testing = false
                        onMessage("${plugin.meta.name}：$result")
                        onChanged()
                    }
                })
            if (plugin.meta.userVariableKeys.isNotEmpty()) {
                MusicChip("填写变量", selected = showVariables,
                    onClick = { showVariables = !showVariables })
            }
            MusicChip("上移", selected = false, enabled = index > 0,
                onClick = { store.move(plugin.id, -1); onChanged() })
            MusicChip("下移", selected = false,
                enabled = index < lastIndex,
                onClick = { store.move(plugin.id, 1); onChanged() })
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { confirmDelete = true },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error)) {
                Text("删除")
            }
        }
        if (showVariables) {
            val existing = remember(plugin.id) {
                repository.library.userVariables(plugin.id)
            }
            val drafts = remember(plugin.id) {
                mutableStateMapOf<String, String>().apply {
                    putAll(existing) }
            }
            plugin.meta.userVariableKeys.forEach { key ->
                OutlinedTextField(
                    value = drafts[key] ?: "",
                    onValueChange = { drafts[key] = it },
                    label = { Text(key) }, singleLine = true,
                    shape = MusicBowControl,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth())
            }
            dev.yingzhou.app.ui.YzPrimaryButton("保存变量", onClick = {
                repository.library.setUserVariables(plugin.id, drafts.toMap())
                onMessage("变量已加密保存，下次调用音源生效")
                showVariables = false
            }, modifier = Modifier.fillMaxWidth())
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
