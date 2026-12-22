package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.BuildConfig
import dev.yingzhou.app.plugin.InstalledPlugin
import dev.yingzhou.app.plugin.PluginPackage
import dev.yingzhou.app.plugin.PluginRuntime
import dev.yingzhou.app.plugin.PluginStore
import dev.yingzhou.app.plugin.PluginSlots
import dev.yingzhou.app.plugin.PluginExamples
import dev.yingzhou.app.plugin.YzPluginManifestRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.InlineEmptyState

// 作者：无聊
// 插件管理：粘贴单 JSON / URL 安装、启用禁用、更新检查、卸载、能力试运行。
// 插件只描述取流，宿主原生播放；脚本在 Rhino 沙箱运行。

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginManagerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { PluginStore(context) }
    var plugins by remember { mutableStateOf(store.list()) }
    var pasteText by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingForce by remember { mutableStateOf<PluginPackage?>(null) }
    // 优化25：安装前权限确认（危险权限明示），确认后才真正落盘。
    var pendingInstall by remember { mutableStateOf<PluginPackage?>(null) }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("读不到所选文件")
                    PluginPackage.read(bytes, BuildConfig.VERSION_NAME)
                }
            }.onSuccess { pendingInstall = it }
                .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "插件解析失败") }
        }
    }
    // 功能设计升级（37H）：搜索 + 启用状态筛选，插件多了不用逐个翻。
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableIntStateOf(0) } // 0 全部 1 已启用 2 已禁用
    val enabledCount = plugins.count { it.enabled }
    val visible = plugins.filter { plugin ->
        (statusFilter == 0 || (statusFilter == 1) == plugin.enabled) &&
            (query.isBlank() || listOf(plugin.manifest.name, plugin.manifest.author,
                plugin.manifest.id).any { it.contains(query.trim(), ignoreCase = true) })
    }

    fun refresh() { plugins = store.list() }
    fun install(pkg: PluginPackage, force: Boolean = false): Boolean {
        var installed = false
        runCatching { store.install(pkg, force) }
            .onSuccess { installed = true; message = "已安装 ${it.manifest.name} ${it.manifest.version}"; refresh() }
            .onFailure {
                if (!force && it.message?.contains("不是升级") == true) {
                    pendingForce = pkg
                    message = it.message + "。可点下方按钮强制重装。"
                } else message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "安装失败")
            }
        return installed
    }

    Scaffold(containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.appearance.ZoneSubHeader(
            title = "插件", subtitle = "安装启用更新 · 沙箱运行", eyebrow = "设置", onBack = onBack)
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                // 优化25 总览舱（11/18 同语言）：规模与插槽一眼看清。
                val slotMap = PluginSlots.resolve(plugins)
                SettingsSection("插件总览",
                    description = "共 ${plugins.size} 个 · 已启用 $enabledCount · 已禁用 ${plugins.size - enabledCount} · 已注册插槽 ${PluginSlots.totalCount(plugins)} 个",
                    trailing = "${plugins.size}") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (slotMap.isEmpty()) Text("暂无插槽入口：启用声明了插槽的插件后，入口会出现在这里与对应位置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        slotMap.entries.sortedBy { it.key }.forEach { (slot, entries) ->
                            Text("${YzPluginManifestRules.slotLabel(slot)}：" +
                                entries.joinToString("、") { "${it.title}（${it.pluginName}）" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            dev.yingzhou.app.ui.YzTonalButton("从文件导入插件", onClick = {
                                filePicker.launch(arrayOf("*/*"))
                            }, modifier = Modifier.weight(1f))
                            dev.yingzhou.app.ui.YzTonalButton("安装示例阅读插件", onClick = {
                                runCatching { PluginPackage.read(
                                    PluginExamples.readingDemoJson().toByteArray(Charsets.UTF_8),
                                    BuildConfig.VERSION_NAME) }
                                    .onSuccess { pendingInstall = it }
                                    .onFailure { message = "示例插件解析失败：${it.message}" }
                            }, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            item {
                SettingsSection("安装插件", description = "粘贴单 JSON 插件，或填 https 插件包地址（.yzp/JSON）。脚本在沙箱运行，只描述取流。") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(pasteText, { pasteText = it }, label = { Text("粘贴插件 JSON") },
                            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                        dev.yingzhou.app.ui.YzPrimaryButton("安装粘贴的插件", onClick = {
                            runCatching { PluginPackage.read(pasteText.toByteArray(Charsets.UTF_8), BuildConfig.VERSION_NAME) }
                                .onSuccess { pendingInstall = it; pasteText = "" }
                                .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "插件解析失败") }
                        }, enabled = pasteText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(urlText, { urlText = it }, label = { Text("插件包 URL（https）") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        dev.yingzhou.app.ui.YzTonalButton(
                            if (busy) "下载中…" else "从 URL 安装", onClick = {
                            busy = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        require(urlText.startsWith("https://")) { "插件地址必须 https" }
                                        val text = PluginRuntime.httpGet(urlText.trim())
                                        PluginPackage.read(text.toByteArray(Charsets.UTF_8), BuildConfig.VERSION_NAME)
                                    }
                                }.onSuccess { pendingInstall = it }
                                    .onFailure { message = dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "下载失败") }
                                busy = false
                            }
                        }, enabled = urlText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth())
                        pendingForce?.let { pkg ->
                            dev.yingzhou.app.ui.YzDangerButton(
                                "强制重装 ${pkg.manifest.name} ${pkg.manifest.version}",
                                onClick = { install(pkg, force = true); pendingForce = null },
                                modifier = Modifier.fillMaxWidth())
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (message.isNotBlank()) Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(message, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = { message = "" }) { Text("关闭") }
                        }
                    }
                }
            }
            item {
                SettingsSection("已安装插件",
                    description = if (plugins.isEmpty()) null
                        else "共 ${plugins.size} 个 · 已启用 $enabledCount · 已禁用 ${plugins.size - enabledCount}",
                    trailing = if (plugins.isEmpty()) "" else "${visible.size}/${plugins.size}") {
                    if (plugins.isEmpty()) {
                        InlineEmptyState(
                            "暂无插件", "在上方粘贴插件 JSON 或填 URL 安装，安装后可启用、更新与试运行。",
                            icon = dev.yingzhou.app.ui.appGlyph("code"),
                            modifier = Modifier.padding(16.dp))
                    } else {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(query, { query = it.take(80) },
                                label = { Text("搜索插件名称、作者或 ID") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                trailingIcon = {
                                    if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("清空") }
                                })
                            Row(Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                listOf("全部 ${plugins.size}", "已启用 $enabledCount",
                                    "已禁用 ${plugins.size - enabledCount}").forEachIndexed { index, label ->
                                    dev.yingzhou.app.ui.YzChip(label, selected = statusFilter == index,
                                        onClick = { statusFilter = index })
                                }
                            }
                            // 批量操作走三级（文字键），与单插件的启用芯片区分层级；
                            // 只在确有可批量对象时出现，不摆无效按键。
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (enabledCount < plugins.size) TextButton(onClick = {
                                    plugins.filterNot { it.enabled }.forEach { store.setEnabled(it.manifest.id, true) }
                                    refresh(); message = "已全部启用（${plugins.size} 个）"
                                }) { Text("全部启用") }
                                if (enabledCount > 0) TextButton(onClick = {
                                    plugins.filter { it.enabled }.forEach { store.setEnabled(it.manifest.id, false) }
                                    refresh(); message = "已全部禁用，插件文件保留"
                                }) { Text("全部禁用") }
                            }
                        }
                    }
                }
            }
            if (plugins.isNotEmpty() && visible.isEmpty()) {
                item {
                    InlineEmptyState("没有匹配的插件", "换个关键词，或清空搜索与状态筛选看全部。",
                        icon = dev.yingzhou.app.ui.appGlyph("search"),
                        actionLabel = "查看全部",
                        onAction = { query = ""; statusFilter = 0 })
                }
            }
            items(visible, key = { it.manifest.id }) { plugin ->
                PluginRow(plugin, store, onChanged = { refresh() },
                    onMessage = { message = it }, scope = scope)
            }
        }
    }
    pendingInstall?.let { pkg ->
        val m = pkg.manifest
        val perms = YzPluginManifestRules.effectivePermissions(m)
        val danger = perms intersect YzPluginManifestRules.DANGEROUS_PERMISSIONS
        dev.yingzhou.app.ui.YzConfirmDialog(
            title = "安装「${m.name}」${m.version}？",
            body = buildString {
                if (m.description.isNotBlank()) append(m.description + "\n\n")
                append("作者 ${m.author} · 类型 ${typeLabel(m.type?.name)}\n")
                append("权限：" + if (perms.isEmpty()) "无" else
                    perms.sorted().joinToString("、") { YzPluginManifestRules.permissionLabel(it) })
                if (m.permissions.isEmpty()) append("（旧包未声明，按遗留兼容）")
                if (m.networkDomains.isNotEmpty())
                    append("\n可访问域名：" + m.networkDomains.joinToString("、"))
                if (m.slots.isNotEmpty()) append("\n入口位置：" +
                    m.slots.joinToString("、") { YzPluginManifestRules.slotLabel(it.slot) + "「" + it.title + "」" })
                if (danger.isNotEmpty()) append("\n\n⚠ 含危险权限：" +
                    danger.sorted().joinToString("、") { YzPluginManifestRules.permissionLabel(it) } +
                    "，只装你信任来源的插件。")
                append("\n插件在沙箱运行，拿不到系统权限与其它插件数据。")
            },
            confirmLabel = "确认安装",
            onConfirm = { pendingInstall = null; install(pkg) },
            onDismiss = { pendingInstall = null })
    }
}

@Composable
private fun PluginRow(
    plugin: InstalledPlugin, store: PluginStore,
    onChanged: () -> Unit, onMessage: (String) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    val m = plugin.manifest
    var testing by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var confirmingRemove by remember { mutableStateOf(false) }
    SettingsSection("") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${m.name} ${m.version}", style = MaterialTheme.typography.titleMedium)
            Text("${typeLabel(m.type?.name)} · 作者 ${m.author}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("运行时：${if (m.entry.endsWith(".py")) "Python" else "JavaScript"} · 能力：${m.capabilities.sorted().joinToString("、")}" +
                if (m.homeGroup.isNotBlank()) " · 首页分组 ${m.homeGroup}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (m.description.isNotBlank()) Text(m.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("权限：" + YzPluginManifestRules.effectivePermissions(m).sorted()
                .joinToString("、") { YzPluginManifestRules.permissionLabel(it) } +
                if (m.slots.isNotEmpty()) " · 入口：" + m.slots.joinToString("、") {
                    YzPluginManifestRules.slotLabel(it.slot) + "「" + it.title + "」" } else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                dev.yingzhou.app.ui.YzChip(if (plugin.enabled) "已启用" else "已禁用", selected = plugin.enabled, onClick = { store.setEnabled(m.id, !plugin.enabled); onChanged() })
                dev.yingzhou.app.ui.YzChip(
                    if (checking) "检查中…" else "检查更新", selected = false,
                    enabled = !checking, onClick = {
                    if (m.updateUrl.isBlank()) { onMessage("${m.name} 未声明更新地址"); return@YzChip }
                    checking = true
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val text = PluginRuntime.httpGet(m.updateUrl)
                                PluginPackage.read(text.toByteArray(Charsets.UTF_8), BuildConfig.VERSION_NAME)
                            }
                        }.onSuccess { pkg ->
                            if (dev.yingzhou.app.plugin.YzPluginManifestRules.isUpgrade(m, pkg.manifest)) {
                                runCatching { store.install(pkg) }
                                    .onSuccess { onMessage("已更新 ${m.name} 到 ${pkg.manifest.version}"); onChanged() }
                                    .onFailure { onMessage(dev.yingzhou.app.diagnostics.HumanError.sanitize(it.message, "更新失败")) }
                            } else onMessage("${m.name} 已是最新 ${m.version}")
                        }.onFailure { onMessage("检查更新失败：${it.message}") }
                        checking = false
                    }
                })
                if (store.hasBackup(m.id)) dev.yingzhou.app.ui.YzChip("回退上一版",
                    selected = false, onClick = {
                        val restored = store.rollback(m.id)
                        if (restored != null) {
                            onMessage("已回退 ${m.name} 到 ${restored.manifest.version}"); onChanged()
                        } else onMessage("没有可回退的备份")
                    })
                // 危险操作降为三级文字键 + 二次确认，不再与检查更新同级误触。
                TextButton(onClick = { confirmingRemove = true }) {
                    Text("卸载", color = MaterialTheme.colorScheme.error)
                }
            }
            dev.yingzhou.app.ui.YzTonalButton(
                if (testing) "试运行中…" else if (!plugin.enabled) "试运行（需先启用）" else "试运行",
                onClick = {
                testing = true
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val capability = m.capabilities.firstOrNull { it in setOf("home", "search", "detail") }
                                ?: m.capabilities.first()
                            val kv = store.kv(m.id)
                            PluginRuntime.callAny(plugin, store.scriptText(m.id), capability,
                                """{"keyword":"测试","page":1}""", kv,
                                onKvChanged = { store.saveKv(m.id, it) },
                                // 优化28：连续失败达上限自动停用并刷新列表，防坏插件反复拖慢。
                                onAutoDisable = { store.setEnabled(it, false) })
                        }
                    }.onSuccess { onMessage("${m.name} 试运行成功，返回 ${it.length} 字符 JSON") }
                        .onFailure { onMessage("${m.name} 试运行失败：${it.message}") }
                    testing = false
                }
            }, enabled = plugin.enabled && !testing, modifier = Modifier.fillMaxWidth())
            if (checking || testing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    if (confirmingRemove) dev.yingzhou.app.ui.YzConfirmDialog(
        title = "卸载插件？",
        body = "将卸载「${m.name} ${m.version}」${if (plugin.enabled) "，它当前已启用，卸载后相关入口会消失" else ""}。插件的本地数据一并移除，重新安装需再次提供插件包。",
        confirmLabel = "确认卸载", destructive = true,
        onConfirm = {
            confirmingRemove = false; store.remove(m.id); onChanged(); onMessage("已卸载 ${m.name}")
        },
        onDismiss = { confirmingRemove = false })
}

private fun typeLabel(type: String?): String = when (type) {
    "VIDEO" -> "影视"; "SHORTDRAMA" -> "短剧"; "COMIC" -> "漫画"; "LIVE" -> "直播"
    "MUSIC" -> "音乐"; "NOVEL" -> "小说"; "AUDIOBOOK" -> "听书"; "SLEEP" -> "音频"
    "TOOL" -> "工具"; "FEATURE" -> "功能"
    else -> "插件"
}
