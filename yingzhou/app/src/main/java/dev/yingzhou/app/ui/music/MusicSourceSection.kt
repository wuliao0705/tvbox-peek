package dev.yingzhou.app.ui.music

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import dev.yingzhou.app.ui.YzSwitch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

// 作者：无聊
// 音乐音源专区：内置 Audius/Openverse 实时源 + 管理用户导入脚本；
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
    var importMode by remember { mutableStateOf(-1) }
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
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0全部 1已启用 2 MusicFree 3洛雪
    var expandedId by remember { mutableStateOf<String?>(null) }
    var testingAll by remember { mutableStateOf(false) }
    val shown = plugins.withIndex().filter { (_, plugin) ->
        (filter == 0 || (filter == 1 && plugin.enabled) ||
            (filter == 2 && plugin.meta.kind == MusicPluginKind.MUSICFREE) ||
            (filter == 3 && plugin.meta.kind == MusicPluginKind.LX_SCRIPT)) &&
            (query.isBlank() || plugin.meta.name.contains(query, true) ||
                plugin.meta.author.contains(query, true))
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 紧凑状态行：不再摆大状态舱和长说明，一行说清构成与分工。
        Row(
            Modifier.fillMaxWidth().musicGlassCard()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            dev.yingzhou.app.ui.YzSourceIconTile(
                kind = dev.yingzhou.app.ui.YzIconKind.JS_SOURCE,
                badge = "JS", size = 36.dp,
                active = enabledPlugins.isNotEmpty())
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    if (plugins.isEmpty()) "还没有音源"
                    else "已启用 ${enabledPlugins.size}/${plugins.size} 条",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold, maxLines = 1)
                Text(
                    if (plugins.isEmpty())
                        "导入自己备好的 MusicFree / 洛雪脚本"
                    else "MusicFree $musicFreeCount · 洛雪 $lxCount · 越靠前越先试",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (plugins.isNotEmpty()) {
                MusicChip(if (testingAll) "检测中" else "全部检测",
                    selected = false, enabled = !testingAll && enabledPlugins.isNotEmpty(),
                    onClick = {
                        testingAll = true
                        scope.launch {
                            var ok = 0
                            enabledPlugins.forEach { plugin ->
                                if (repository.testPlugin(plugin).startsWith("可用")) ok++
                            }
                            testingAll = false
                            plugins = store.list()
                            onMessage("音源检测完成：$ok/${enabledPlugins.size} 条可用")
                        }
                    })
            }
        }
        // 导入入口一行四键；点开哪种才露哪种，不常驻大卡。
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MusicChip("文件导入", selected = importMode == 1, onClick = {
                importMode = if (importMode == 1) -1 else 1
                if (importMode == 1) filePicker.launch(arrayOf(
                    "text/javascript", "application/javascript", "text/plain", "*/*"))
            })
            MusicChip("链接导入", selected = importMode == 2,
                onClick = { importMode = if (importMode == 2) -1 else 2 })
            MusicChip("粘贴脚本", selected = importMode == 0,
                onClick = { importMode = if (importMode == 0) -1 else 0 })
        }
        if (importMode == 1) {
            Text("支持 .js 单文件与 zip 多音源包；rar 请先解压。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (importMode == 0 || importMode == 2) {
            Column(
                Modifier.fillMaxWidth().musicGlassCard()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (importMode == 0) {
                    OutlinedTextField(scriptText, { scriptText = it },
                        label = { Text("粘贴音源脚本") },
                        placeholder = { Text("把 .js 脚本全文粘到这里") },
                        minLines = 3, maxLines = 6, shape = MusicBowControl,
                        modifier = Modifier.fillMaxWidth())
                    dev.yingzhou.app.ui.YzPrimaryButton(
                        if (busy) "导入中…" else "导入音源脚本", onClick = {
                            val pasted = scriptText; busy = true
                            scope.launch {
                                val imported = withContext(Dispatchers.IO) {
                                    store.import(pasted, "pasted.js") }
                                imported.onSuccess {
                                        onMessage("已导入音源 ${it.meta.name}")
                                        plugins = store.list(); scriptText = ""
                                        importMode = -1 }
                                    .onFailure { onMessage(it.message ?: "导入失败") }
                                busy = false
                            }
                        }, enabled = scriptText.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth())
                } else {
                    OutlinedTextField(linkText, { linkText = it },
                        label = { Text("音源脚本链接 https://….js") },
                        placeholder = { Text("分享文字也可，自动抠链接") },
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
                                    runCatching { PluginRuntime.httpGet(url) } }
                                result.onSuccess { script ->
                                    val imported = withContext(Dispatchers.IO) {
                                        store.import(script,
                                            url.substringAfterLast('/')
                                                .substringBefore('?')
                                                .ifBlank { "link.js" }) }
                                    imported.onSuccess {
                                            onMessage("已导入音源 ${it.meta.name}")
                                            plugins = store.list(); linkText = ""
                                            importMode = -1 }
                                        .onFailure {
                                            onMessage(it.message ?: "导入失败") }
                                }.onFailure {
                                    onMessage("下载音源失败：" +
                                        (it.message ?: it.javaClass.simpleName)) }
                                busy = false
                            }
                        }, enabled = linkText.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (plugins.isEmpty()) {
            InlineEmptyState(
                "暂无导入音源", "内置 Audius / Openverse 已可搜可播；导入洛雪 / MusicFree 可听中文曲库。",
                icon = dev.yingzhou.app.ui.appGlyph("code"),
            )
        } else {
            OutlinedTextField(query, { query = it },
                placeholder = { Text("搜索音源名称或作者") },
                leadingIcon = { dev.yingzhou.app.ui.SvgIcon("search", null,
                    Modifier.size(18.dp)) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) {
                        dev.yingzhou.app.ui.SvgIcon("close", "清空搜索",
                            Modifier.size(18.dp)) } }
                } else null,
                singleLine = true, shape = MusicBowControl,
                modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("全部 ${plugins.size}", "已启用 ${enabledPlugins.size}",
                    "MusicFree", "洛雪").forEachIndexed { index, label ->
                    MusicChip(label, selected = filter == index,
                        onClick = { filter = index })
                }
            }
            if (shown.isEmpty()) {
                InlineEmptyState("没有符合的音源", "换个关键词或筛选看看。",
                    icon = dev.yingzhou.app.ui.appGlyph("search"))
            }
            shown.forEach { (index, plugin) ->
                MusicPluginRow(repository, plugin, index, plugins.lastIndex,
                    expanded = expandedId == plugin.id,
                    onToggleExpand = {
                        expandedId = if (expandedId == plugin.id) null else plugin.id
                    },
                    onChanged = { plugins = store.list() }, onMessage = onMessage)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("洛雪源可直接搜歌播放；MusicFree 另带榜单歌单。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    plugins.forEach { store.setEnabled(it.id, true) }
                    plugins = store.list(); onMessage("已全部启用")
                }) { Text("全部启用") }
                TextButton(onClick = {
                    plugins.forEach { store.setEnabled(it.id, false) }
                    plugins = store.list(); onMessage("已全部停用")
                }) { Text("全部停用") }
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
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onChanged: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val store = repository.store
    val libraryChanges by repository.library.changes.collectAsStateWithLifecycle()
    var showVariables by remember(plugin.id) { mutableStateOf(false) }
    var confirmDelete by remember(plugin.id) { mutableStateOf(false) }
    var testing by remember(plugin.id) { mutableStateOf(false) }
    val rowScope = rememberCoroutineScope()
    if (confirmDelete) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "删除这个音源？",
        body = "将移除「${plugin.meta.name.ifBlank { "未命名音源" }}」及其填写的变量，删除后需重新导入。",
        confirmLabel = "删除", destructive = true,
        onConfirm = { confirmDelete = false; store.remove(plugin.id); onChanged() },
        onDismiss = { confirmDelete = false })
    val health = remember(plugin.id, libraryChanges) {
        repository.library.sourceHealth(plugin.id) }
    val healthLabel = dev.yingzhou.app.music.MusicSourceHealthRules.label(health)
    Column(
        Modifier.fillMaxWidth().musicGlassCard()
            .then(if (plugin.enabled) Modifier.border(1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = .38f),
                MusicBowCard) else Modifier)
            .alpha(if (plugin.enabled) 1f else .66f)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = MUSIC_SOURCE_ROW_MIN_DP.dp)
            .clickable(role = androidx.compose.ui.semantics.Role.Button,
                onClick = onToggleExpand),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            dev.yingzhou.app.ui.YzSourceIconTile(
                kind = dev.yingzhou.app.ui.YzIconKind.JS_SOURCE,
                badge = if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT) "LX" else "MF",
                size = 36.dp, active = plugin.enabled, enabled = plugin.enabled)
            Column(Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary)
                    Text(plugin.meta.name.ifBlank { "未命名音源" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, false))
                    Box(Modifier.size(7.dp).clip(CircleShape).background(
                        when {
                            !plugin.enabled -> MaterialTheme.colorScheme.outline
                            health != null && health.success > 0 ->
                                MaterialTheme.colorScheme.primary
                            health != null && health.failure > 0 ->
                                MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }))
                }
                Text(
                    listOf(
                        if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT)
                            "洛雪" else "MusicFree",
                        plugin.meta.author, plugin.meta.version, healthLabel,
                        if (plugin.enabled) "" else "已停用",
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            dev.yingzhou.app.ui.SvgIcon("chevron",
                if (expanded) "收起详情" else "展开详情",
                Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
            YzSwitch(checked = plugin.enabled, onCheckedChange = {
                store.setEnabled(plugin.id, it); onChanged()
                onMessage(if (it) "已启用 ${plugin.meta.name}"
                    else "已停用 ${plugin.meta.name}")
            })
        }
        if (expanded) {
            val caps = plugin.meta.capabilities.joinToString(" / ")
            if (caps.isNotBlank()) Text("能力：$caps",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MusicChip(healthLabel,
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
                    MusicChip("变量", selected = showVariables,
                        onClick = { showVariables = !showVariables })
                }
                MusicChip("上移", selected = false, enabled = index > 0,
                    onClick = { store.move(plugin.id, -1); onChanged() })
                MusicChip("下移", selected = false, enabled = index < lastIndex,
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
                    repository.library.userVariables(plugin.id) }
                val drafts = remember(plugin.id) {
                    mutableStateMapOf<String, String>().apply { putAll(existing) } }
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
