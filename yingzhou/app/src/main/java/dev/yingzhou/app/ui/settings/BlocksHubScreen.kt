package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.data.readTextBounded

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.InlineEmptyState

// 作者：无聊
// 更多区块：音乐音源、弹幕聚合。公众号视频/B站抖音订阅/追剧日历/换源自愈探活已撤（2026-12-16）。

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlocksHubScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("") }

    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text("更多区块") },
            navigationIcon = { IconButton(onClick = onBack) {
                dev.yingzhou.app.ui.SvgIcon("arrow", "返回", Modifier.size(22.dp)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (message.isNotBlank()) item {
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            // 区块编辑模式：顺序/隐藏来自便捷中心，立即生效。
            val blockLayout = dev.yingzhou.app.convenience.SectionEditStore(context)
                .read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_BLOCKS)
            blockLayout.visibleKeys(dev.yingzhou.app.convenience.SectionCatalogs.BLOCKS)
                .forEach { key ->
                    item(key = "block:$key") {
                        when (key) {
                            "music" -> if (dev.yingzhou.app.convenience.ZoneVisibilityStore(context)
                                    .visible(dev.yingzhou.app.convenience.Zones.MUSIC))
                                MusicSection { message = it }
                            "danmaku" -> DanmakuSection { message = it }
                        }
                    }
                }
        }
    }
}

@Composable
private fun MusicSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { MusicStore(context) }
    var plugins by remember { mutableStateOf(store.list()) }
    var scriptText by remember { mutableStateOf("") }
    var linkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val script = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.readTextBounded(4 * 1024 * 1024)
                }.getOrNull()
            }
            if (script.isNullOrBlank()) onMessage("音源文件读取失败")
            else store.import(script, uri.lastPathSegment ?: "imported.js")
                .onSuccess { onMessage("已导入音源 ${it.meta.name}"); plugins = store.list() }
                .onFailure { onMessage(it.message ?: "导入失败") }
        }
    }
    SettingsSection("音乐音源", description = "洛雪 / MusicFree：粘贴、文件、链接导入；上下排序定优先序") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (plugins.isEmpty()) InlineEmptyState(
                "暂无音源脚本", "在下方粘贴脚本导入，导入后按顺序优先取链。",
                icon = dev.yingzhou.app.ui.appGlyph("code"))
            plugins.forEachIndexed { index, plugin ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(plugin.meta.name.ifBlank { plugin.fileName }.ifBlank { plugin.fileName },
                            style = MaterialTheme.typography.bodyLarge)
                        Text("${plugin.meta.kind} · ${plugin.meta.author} ${plugin.meta.version}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { store.move(plugin.id, -1); plugins = store.list() },
                        enabled = index > 0) {
                        dev.yingzhou.app.ui.SvgIcon("up", "上移", Modifier.size(20.dp)) }
                    IconButton(onClick = { store.move(plugin.id, 1); plugins = store.list() },
                        enabled = index < plugins.lastIndex) {
                        dev.yingzhou.app.ui.SvgIcon("down", "下移", Modifier.size(20.dp)) }
                    FilterChip(selected = plugin.enabled, onClick = {
                        store.setEnabled(plugin.id, !plugin.enabled); plugins = store.list()
                    }, label = { Text(if (plugin.enabled) "启用" else "禁用") })
                    OutlinedButton(onClick = { store.remove(plugin.id); plugins = store.list() }) {
                        Text("删除")
                    }
                }
            }
            dev.yingzhou.app.ui.music.LxPresetPicker(store, onMessage) { plugins = store.list() }
            OutlinedTextField(scriptText, { scriptText = it }, label = { Text("粘贴音源脚本") },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    filePicker.launch(arrayOf("text/javascript", "application/javascript",
                        "text/plain", "*/*"))
                }, modifier = Modifier.weight(1f)) { Text("从文件导入") }
                OutlinedButton(onClick = {
                    val url = linkText.trim()
                    if (!url.startsWith("http")) { onMessage("请填音源脚本链接"); return@OutlinedButton }
                    busy = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { PluginRuntime.httpGet(url) }
                        }
                        result.onSuccess { script ->
                            store.import(script, url.substringAfterLast('/').ifBlank { "link.js" })
                                .onSuccess { onMessage("已导入音源 ${it.meta.name}")
                                    plugins = store.list(); linkText = "" }
                                .onFailure { onMessage(it.message ?: "导入失败") }
                        }.onFailure { onMessage("下载音源失败：${it.message ?: it.javaClass.simpleName}") }
                        busy = false
                    }
                }, enabled = linkText.isNotBlank() && !busy,
                    modifier = Modifier.weight(1f)) { Text(if (busy) "下载中…" else "从链接导入") }
            }
            OutlinedTextField(linkText, { linkText = it }, label = { Text("音源脚本链接 https://….js") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                store.import(scriptText, "pasted.js")
                    .onSuccess { onMessage("已导入音源 ${it.meta.name}"); plugins = store.list(); scriptText = "" }
                    .onFailure { onMessage(it.message ?: "导入失败") }
            }, enabled = scriptText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("导入音源脚本")
            }
        }
    }
}

@Composable
private fun DanmakuSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { dev.yingzhou.app.player.DanmakuPrefsStore(context) }
    var prefs by remember { mutableStateOf(store.read()) }
    var baseText by remember { mutableStateOf(store.serviceBase) }
    fun update(next: dev.yingzhou.app.player.DanmakuPrefs) {
        prefs = next.normalized(); store.write(prefs)
    }
    SettingsSection("弹幕聚合", description = "danmu_api 服务地址与弹幕密度速度；播放页自动匹配挂载") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsSwitchRow("启用弹幕聚合", "按片名集号匹配弹幕库",
                checked = prefs.enabled, onCheckedChange = { update(prefs.copy(enabled = it)) })
            OutlinedTextField(baseText, { baseText = it },
                label = { Text("danmu_api 服务地址") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                store.serviceBase = baseText; baseText = store.serviceBase
                onMessage(if (baseText.isBlank()) "已清空弹幕服务地址" else "弹幕服务地址已保存")
            }, modifier = Modifier.fillMaxWidth()) { Text("保存服务地址") }
            DanmakuPresetPicker(onMessage) { baseText = store.serviceBase }
            Text("密度", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.density, { update(prefs.copy(density = it)) }, valueRange = 0.1f..1f)
            Text("速度", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.speed, { update(prefs.copy(speed = it)) }, valueRange = 0.5f..2f)
            Text("不透明度", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.opacity, { update(prefs.copy(opacity = it)) }, valueRange = 0.1f..1f)
            Text("字号", style = MaterialTheme.typography.labelLarge)
            Slider(prefs.fontScale, { update(prefs.copy(fontScale = it)) }, valueRange = 0.7f..1.6f)
        }
    }
}


/**
 * 弹幕预置选择器：公共实例点选启用（先探活更稳），另给自部署方案入口。
 * 公共实例来自上游 danmu_api 默认兜底与 ForwardWidgets 公开列表，随时可能失效。
 */
@Composable
internal fun DanmakuPresetPicker(onMessage: (String) -> Unit, onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busyBase by remember { mutableStateOf("") }
    Text("可选预置（公共实例可用性以探活为准）", style = MaterialTheme.typography.labelLarge)
    dev.yingzhou.app.player.DanmakuPresets.valid().forEach { preset ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(preset.name, style = MaterialTheme.typography.bodyMedium)
                Text("${preset.base} · ${preset.note}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            OutlinedButton(onClick = {
                busyBase = preset.base
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            dev.yingzhou.app.plugin.PluginRuntime.httpGet(
                                dev.yingzhou.app.player.DanmakuConfigs.probeUrl(preset.base))
                        }.isSuccess
                    }
                    onMessage(if (ok) "探活通过：${preset.name}" else "探活失败：${preset.name}，换一条或自部署")
                    busyBase = ""
                }
            }, enabled = busyBase.isBlank()) { Text(if (busyBase == preset.base) "探活中" else "探活") }
            Button(onClick = {
                val saved = dev.yingzhou.app.player.DanmakuConfigStore(context)
                    .upsert(preset.name, preset.base)
                if (saved != null) { onChanged(); onMessage("已启用弹幕预置：${preset.name}") }
                else onMessage("预置地址不合法")
            }) { Text("启用") }
        }
    }
    var showTutorial by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { showTutorial = !showTutorial }, modifier = Modifier.fillMaxWidth()) {
        Text(if (showTutorial) "收起配置教程" else "配置教程：怎么选 / 怎么自部署")
    }
    if (showTutorial) {
        dev.yingzhou.app.player.DanmakuPresets.TUTORIAL.forEach { (title, body) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(body, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Text("其他方案：自部署最稳。GitHub huangxd-/danmu_api 支持 Vercel / Cloudflare / " +
        "Netlify / EdgeOne 一键部署与 Docker，部署后把地址填到上方保存。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW,
                    Uri.parse(dev.yingzhou.app.player.DanmakuPresets.GITHUB_REPO)))
            }.onFailure { onMessage("无法打开浏览器，请手动访问 github.com/huangxd-/danmu_api") }
        }, modifier = Modifier.weight(1f)) { Text("打开 GitHub 一键部署") }
        val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
        OutlinedButton(onClick = {
            clipboard.setText(androidx.compose.ui.text.AnnotatedString(
                dev.yingzhou.app.player.DanmakuPresets.DOCKER_CMD))
            onMessage("Docker 部署命令已复制")
        }, modifier = Modifier.weight(1f)) { Text("复制 Docker 命令") }
    }
}
