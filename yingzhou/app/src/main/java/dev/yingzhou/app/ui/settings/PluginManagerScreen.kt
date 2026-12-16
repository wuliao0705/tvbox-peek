package dev.yingzhou.app.ui.settings

import androidx.compose.foundation.layout.*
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

    fun refresh() { plugins = store.list() }
    fun install(pkg: PluginPackage, force: Boolean = false) {
        runCatching { store.install(pkg, force) }
            .onSuccess { message = "已安装 ${it.manifest.name} ${it.manifest.version}"; refresh() }
            .onFailure {
                if (!force && it.message?.contains("不是升级") == true) {
                    pendingForce = pkg
                    message = it.message + "。可点下方按钮强制重装。"
                } else message = it.message ?: "安装失败"
            }
    }

    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text("插件") },
            navigationIcon = { IconButton(onClick = onBack) {
                dev.yingzhou.app.ui.SvgIcon("arrow", "返回", Modifier.size(22.dp)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                SettingsSection("安装插件", description = "粘贴单 JSON 插件，或填 https 插件包地址（.yzp/JSON）。脚本在沙箱运行，只描述取流。") {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(pasteText, { pasteText = it }, label = { Text("粘贴插件 JSON") },
                            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            runCatching { PluginPackage.read(pasteText.toByteArray(Charsets.UTF_8), BuildConfig.VERSION_NAME) }
                                .onSuccess { install(it); pasteText = "" }
                                .onFailure { message = it.message ?: "插件解析失败" }
                        }, enabled = pasteText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                            Text("安装粘贴的插件")
                        }
                        OutlinedTextField(urlText, { urlText = it }, label = { Text("插件包 URL（https）") },
                            singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = {
                            busy = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        require(urlText.startsWith("https://")) { "插件地址必须 https" }
                                        val text = PluginRuntime.httpGet(urlText.trim())
                                        PluginPackage.read(text.toByteArray(Charsets.UTF_8), BuildConfig.VERSION_NAME)
                                    }
                                }.onSuccess { install(it) }
                                    .onFailure { message = it.message ?: "下载失败" }
                                busy = false
                            }
                        }, enabled = urlText.isNotBlank() && !busy, modifier = Modifier.fillMaxWidth()) {
                            Text(if (busy) "下载中…" else "从 URL 安装")
                        }
                        pendingForce?.let { pkg ->
                            OutlinedButton(onClick = { install(pkg, force = true); pendingForce = null },
                                modifier = Modifier.fillMaxWidth()) {
                                Text("强制重装 ${pkg.manifest.name} ${pkg.manifest.version}")
                            }
                        }
                        if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (plugins.isEmpty()) {
                item {
                    SettingsSection("已安装插件") {
                        InlineEmptyState(
                            "暂无插件", "安装后可在这里启用、禁用、更新与试运行。",
                            icon = dev.yingzhou.app.ui.appGlyph("code"),
                            modifier = Modifier.padding(16.dp))
                    }
                }
            }
            items(plugins, key = { it.manifest.id }) { plugin ->
                PluginRow(plugin, store, onChanged = { refresh() },
                    onMessage = { message = it }, scope = scope)
            }
        }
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
    SettingsSection("") {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${m.name} ${m.version}", style = MaterialTheme.typography.titleMedium)
            Text("${typeLabel(m.type?.name)} · 作者 ${m.author} · ${m.id}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("能力：${m.capabilities.sorted().joinToString("、")}" +
                if (m.homeGroup.isNotBlank()) " · 首页分组 ${m.homeGroup}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = plugin.enabled,
                    onClick = { store.setEnabled(m.id, !plugin.enabled); onChanged() },
                    label = { Text(if (plugin.enabled) "已启用" else "已禁用") })
                OutlinedButton(onClick = {
                    if (m.updateUrl.isBlank()) { onMessage("${m.name} 未声明更新地址"); return@OutlinedButton }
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
                                    .onFailure { onMessage(it.message ?: "更新失败") }
                            } else onMessage("${m.name} 已是最新 ${m.version}")
                        }.onFailure { onMessage("检查更新失败：${it.message}") }
                    }
                }) { Text("检查更新") }
                OutlinedButton(onClick = { store.remove(m.id); onChanged(); onMessage("已卸载 ${m.name}") }) {
                    Text("卸载")
                }
            }
            OutlinedButton(onClick = {
                testing = true
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            val capability = m.capabilities.firstOrNull { it in setOf("home", "search", "detail") }
                                ?: m.capabilities.first()
                            val kv = store.kv(m.id)
                            PluginRuntime.call(plugin, store.scriptText(m.id), capability,
                                """{"keyword":"测试","page":1}""", kv,
                                onKvChanged = { store.saveKv(m.id, it) })
                        }
                    }.onSuccess { onMessage("${m.name} 试运行成功，返回 ${it.length} 字符 JSON") }
                        .onFailure { onMessage("${m.name} 试运行失败：${it.message}") }
                    testing = false
                }
            }, enabled = plugin.enabled && !testing) {
                Text(if (testing) "试运行中…" else "试运行")
            }
        }
    }
}

private fun typeLabel(type: String?): String = when (type) {
    "VIDEO" -> "影视"; "SHORTDRAMA" -> "短剧"; "COMIC" -> "漫画"; "LIVE" -> "直播"
    "MUSIC" -> "音乐"; "NOVEL" -> "小说"; "AUDIOBOOK" -> "听书"; "SLEEP" -> "音频"
    else -> "插件"
}
