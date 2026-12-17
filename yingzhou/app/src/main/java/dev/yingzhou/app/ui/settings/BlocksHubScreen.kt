package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.data.readTextBounded

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.music.MusicPluginKind
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import dev.yingzhou.app.ui.InlineEmptyState
import kotlin.math.roundToInt

// 作者：无聊
// 更多区块：音乐音源、弹幕聚合。公众号视频/B站抖音订阅/追剧日历/换源自愈探活已撤（2026-12-16）。
// 2026-12-17 重做：手风琴单展开 + 区内分段页签，只显一个面板；
// 所有列表行文字整行展示、操作按钮另起一行，杜绝文字列被控件挤成竖排。

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlocksHubScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var message by remember { mutableStateOf("") }
    // 区块编辑模式：顺序/隐藏来自便捷中心，立即生效。
    val musicVisible = dev.yingzhou.app.convenience.ZoneVisibilityStore(context)
        .visible(dev.yingzhou.app.convenience.Zones.MUSIC)
    val visibleKeys = dev.yingzhou.app.convenience.SectionEditStore(context)
        .read(dev.yingzhou.app.convenience.SectionCatalogs.PAGE_BLOCKS)
        .visibleKeys(dev.yingzhou.app.convenience.SectionCatalogs.BLOCKS)
        .filter { it != "music" || musicVisible }
    // 手风琴：同一时刻只展开一个区块，默认展开第一个可见区块。
    var expandedKey by remember { mutableStateOf(visibleKeys.firstOrNull()) }

    Scaffold(containerColor = Color.Transparent, topBar = {
        TopAppBar(title = { Text("更多区块") },
            navigationIcon = { IconButton(onClick = onBack) {
                dev.yingzhou.app.ui.SvgIcon("arrow", "返回", Modifier.size(22.dp)) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (message.isNotBlank()) item {
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp))
            }
            visibleKeys.forEach { key ->
                item(key = "block:$key") {
                    val expanded = expandedKey == key
                    val onToggle = { expandedKey = if (expanded) null else key }
                    when (key) {
                        "music" -> MusicSection(expanded, onToggle) { message = it }
                        "danmaku" -> DanmakuSection(expanded, onToggle) { message = it }
                    }
                }
            }
        }
    }
}

/** 折叠卡：头部整行可点（标题+状态摘要+展开/收起），内容区只在展开时占高。 */
@Composable
private fun BlockCard(
    title: String,
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    SettingsSection("") {
        Surface(onClick = onToggle, color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Text(summary, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                Text(if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                dev.yingzhou.app.ui.SvgIcon("chevron", null,
                    Modifier.graphicsLayer { rotationZ = if (expanded) 90f else 0f },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
            }
        }
        AnimatedVisibility(visible = expanded,
            enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/** 紧凑分段页签：等宽分段，标签短字不挤压；只显示选中面板。 */
@Composable
private fun BlockSegmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            labels.forEachIndexed { index, label ->
                val isSelected = index == selected
                Surface(onClick = { onSelect(index) }, shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else Color.Transparent,
                    contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp))
                }
            }
        }
    }
}

@Composable
private fun MusicSection(expanded: Boolean, onToggle: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { MusicStore(context) }
    var plugins by remember { mutableStateOf(store.list()) }
    var scriptText by remember { mutableStateOf("") }
    var linkText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var importTab by remember { mutableIntStateOf(0) }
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
    val summary = if (plugins.isEmpty()) "暂无音源 · 点开选预置或粘贴导入"
        else "已装 ${plugins.size} 个 · 启用 ${plugins.count { it.enabled }} 个 · 按顺序取链"
    BlockCard("音乐音源", summary, expanded, onToggle) {
        if (plugins.isEmpty()) InlineEmptyState(
            "暂无音源脚本", "在下方选预置、粘贴脚本或从文件/链接导入，导入后按顺序优先取链。",
            icon = dev.yingzhou.app.ui.appGlyph("code"))
        plugins.forEachIndexed { index, plugin ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // 第一行：名称整行（只让位给固定宽的开关），单行省略，永不竖排。
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(plugin.meta.name.ifBlank { plugin.fileName },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (plugin.enabled) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(listOf(
                                when (plugin.meta.kind) {
                                    MusicPluginKind.LX_SCRIPT -> "洛雪 LX"
                                    MusicPluginKind.MUSICFREE -> "MusicFree"
                                    MusicPluginKind.UNKNOWN -> ""
                                },
                                plugin.meta.author, plugin.meta.version)
                                .filter { it.isNotBlank() }.joinToString(" · ")
                                .ifBlank { plugin.fileName },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    Switch(checked = plugin.enabled, onCheckedChange = {
                        store.setEnabled(plugin.id, it); plugins = store.list()
                    })
                }
                // 第二行：优先序 + 操作，独占一行不挤文字。
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("优先序 ${index + 1}${if (plugin.enabled) "" else " · 已禁用"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = { store.move(plugin.id, -1); plugins = store.list() },
                        enabled = index > 0, modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text("上移") }
                    TextButton(onClick = { store.move(plugin.id, 1); plugins = store.list() },
                        enabled = index < plugins.lastIndex,
                        modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text("下移") }
                    TextButton(onClick = { store.remove(plugin.id); plugins = store.list() },
                        modifier = Modifier.heightIn(min = 32.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error)) {
                        Text("删除") }
                }
            }
            if (index < plugins.lastIndex) HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
        }
        BlockSegmented(listOf("预置音源", "粘贴脚本", "文件 · 链接"), importTab) { importTab = it }
        when (importTab) {
            0 -> dev.yingzhou.app.ui.music.LxPresetPicker(store, onMessage, showHeader = false) {
                plugins = store.list() }
            1 -> {
                OutlinedTextField(scriptText, { scriptText = it }, label = { Text("粘贴音源脚本") },
                    minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    store.import(scriptText, "pasted.js")
                        .onSuccess { onMessage("已导入音源 ${it.meta.name}")
                            plugins = store.list(); scriptText = "" }
                        .onFailure { onMessage(it.message ?: "导入失败") }
                }, enabled = scriptText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text("导入音源脚本")
                }
            }
            else -> {
                OutlinedButton(onClick = {
                    filePicker.launch(arrayOf("text/javascript", "application/javascript",
                        "text/plain", "*/*"))
                }, modifier = Modifier.fillMaxWidth()) { Text("从文件导入") }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(linkText, { linkText = it },
                        label = { Text("音源脚本链接 https://….js") }, singleLine = true,
                        modifier = Modifier.weight(1f))
                    Button(onClick = {
                        val url = linkText.trim()
                        if (!url.startsWith("http")) { onMessage("请填音源脚本链接"); return@Button }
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
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(if (busy) "下载中…" else "导入") }
                }
            }
        }
    }
}

@Composable
private fun DanmakuSection(expanded: Boolean, onToggle: () -> Unit, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { dev.yingzhou.app.player.DanmakuPrefsStore(context) }
    var prefs by remember { mutableStateOf(store.read()) }
    var baseText by remember { mutableStateOf(store.serviceBase) }
    var savedBase by remember { mutableStateOf(store.serviceBase) }
    var tab by remember { mutableIntStateOf(0) }
    fun update(next: dev.yingzhou.app.player.DanmakuPrefs) {
        prefs = next.normalized(); store.write(prefs)
    }
    val summary = "${if (prefs.enabled) "已启用" else "已关闭"} · " +
        savedBase.ifBlank { "未设置服务地址" }
    BlockCard("弹幕聚合", summary, expanded, onToggle) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("启用弹幕聚合", style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Text("按片名集号匹配弹幕库，播放页自动挂载",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Switch(checked = prefs.enabled,
                onCheckedChange = { update(prefs.copy(enabled = it)) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(baseText, { baseText = it },
                label = { Text("danmu_api 服务地址") }, singleLine = true,
                modifier = Modifier.weight(1f))
            Button(onClick = {
                store.serviceBase = baseText; baseText = store.serviceBase
                savedBase = store.serviceBase
                onMessage(if (baseText.isBlank()) "已清空弹幕服务地址" else "弹幕服务地址已保存")
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text("保存") }
        }
        BlockSegmented(listOf("预置", "外观", "教程"), tab) { tab = it }
        when (tab) {
            0 -> DanmakuPresetPicker(onMessage, includeTutorial = false) {
                baseText = store.serviceBase; savedBase = store.serviceBase }
            1 -> Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DanmakuSliderRow("密度", prefs.density, 0.1f..1f,
                    "${(prefs.density * 100).roundToInt()}%") {
                    update(prefs.copy(density = it)) }
                DanmakuSliderRow("速度", prefs.speed, 0.5f..2f,
                    "×${(prefs.speed * 10).roundToInt() / 10f}") {
                    update(prefs.copy(speed = it)) }
                DanmakuSliderRow("不透明度", prefs.opacity, 0.1f..1f,
                    "${(prefs.opacity * 100).roundToInt()}%") {
                    update(prefs.copy(opacity = it)) }
                DanmakuSliderRow("字号", prefs.fontScale, 0.7f..1.6f,
                    "×${(prefs.fontScale * 10).roundToInt() / 10f}") {
                    update(prefs.copy(fontScale = it)) }
            }
            else -> DanmakuTutorial(onMessage)
        }
    }
}

/** 标签+滑杆+数值一行：标签定宽短字、数值定宽右对齐，滑杆吃剩余宽。 */
@Composable
private fun DanmakuSliderRow(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    valueText: String, onChange: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.width(52.dp), maxLines = 1)
        Slider(value, onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(valueText, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp), maxLines = 1)
    }
}

/**
 * 弹幕预置选择器：公共实例点选启用（先探活更稳）。
 * 公共实例来自上游 danmu_api 默认兜底与 ForwardWidgets 公开列表，随时可能失效。
 * includeTutorial=false 时只出预置列表（更多区块已把教程拆到独立页签）；
 * 便捷中心等旧入口保持预置+教程同屏。
 */
@Composable
internal fun DanmakuPresetPicker(
    onMessage: (String) -> Unit,
    includeTutorial: Boolean = true,
    // onChanged 保持末位，供旧调用方尾随 lambda。
    onChanged: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busyBase by remember { mutableStateOf("") }
    var showTutorial by remember { mutableStateOf(false) }
    var selectedBase by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("可选预置（公共实例可用性以探活为准）", style = MaterialTheme.typography.labelLarge)
        // 双列点选芯片 + 选中详情操作栏：地址/备注在详情区整行展示，不挤文字。
        val presets = dev.yingzhou.app.player.DanmakuPresets.valid()
        val selected = presets.firstOrNull { it.base == selectedBase } ?: presets.firstOrNull()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            presets.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { preset ->
                        val isSelected = preset.base == selected?.base
                        Surface(onClick = { selectedBase = preset.base },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                            contentColor = if (isSelected)
                                MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp,
                                if (isSelected) MaterialTheme.colorScheme.primary
                                else Color.Transparent),
                            modifier = Modifier.weight(1f)) {
                            Text(preset.name.removePrefix("公共实例 · "),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold
                                    else FontWeight.Normal,
                                textAlign = TextAlign.Center, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 9.dp))
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        selected?.let { preset ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${preset.name} · ${preset.base} · ${preset.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        busyBase = preset.base
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching {
                                    dev.yingzhou.app.plugin.PluginRuntime.httpGet(
                                        dev.yingzhou.app.player.DanmakuConfigs.probeUrl(preset.base))
                                }.isSuccess
                            }
                            onMessage(if (ok) "探活通过：${preset.name}"
                                else "探活失败：${preset.name}，换一条或自部署")
                            busyBase = ""
                        }
                    }, enabled = busyBase.isBlank(), modifier = Modifier.heightIn(min = 36.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)) {
                        Text(if (busyBase == preset.base) "探活中" else "探活") }
                    Button(onClick = {
                        val saved = dev.yingzhou.app.player.DanmakuConfigStore(context)
                            .upsert(preset.name, preset.base)
                        if (saved != null) { onChanged(); onMessage("已启用弹幕预置：${preset.name}") }
                        else onMessage("预置地址不合法")
                    }, modifier = Modifier.heightIn(min = 36.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)) {
                        Text("启用") }
                }
            }
        }
        if (includeTutorial) {
            OutlinedButton(onClick = { showTutorial = !showTutorial },
                modifier = Modifier.fillMaxWidth()) {
                Text(if (showTutorial) "收起配置教程" else "配置教程：怎么选 / 怎么自部署")
            }
            if (showTutorial) DanmakuTutorial(onMessage)
        }
    }
}

/** 弹幕教程与自部署入口（更多区块「教程」页签与便捷中心共用）。 */
@Composable
internal fun DanmakuTutorial(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        dev.yingzhou.app.player.DanmakuPresets.TUTORIAL.forEach { (title, body) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(body, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            }, modifier = Modifier.weight(1f)) { Text("打开 GitHub 一键部署", maxLines = 1,
                overflow = TextOverflow.Ellipsis) }
            val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            OutlinedButton(onClick = {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(
                    dev.yingzhou.app.player.DanmakuPresets.DOCKER_CMD))
                onMessage("Docker 部署命令已复制")
            }, modifier = Modifier.weight(1f)) { Text("复制 Docker 命令", maxLines = 1,
                overflow = TextOverflow.Ellipsis) }
        }
    }
}
