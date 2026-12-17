package dev.yingzhou.app.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.convenience.FileEntry
import dev.yingzhou.app.convenience.FileHub
import dev.yingzhou.app.convenience.SectionCatalogs
import dev.yingzhou.app.convenience.SectionEditStore
import dev.yingzhou.app.convenience.SectionLayout
import dev.yingzhou.app.convenience.SmartHit
import dev.yingzhou.app.convenience.SmartImport
import dev.yingzhou.app.convenience.SmartKind
import dev.yingzhou.app.music.MusicStore
import dev.yingzhou.app.player.DanmakuConfigStore
import dev.yingzhou.app.player.DanmakuConfigs
import dev.yingzhou.app.plugin.PluginRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import dev.yingzhou.app.ui.InlineEmptyState

// 作者：无聊
// 便捷中心：各区块编辑模式 / 快捷导入识别 / 弹幕 API 多配置 / 文件管理 / 备份文件。
// 每项都接已有真实链路（存储、导入、恢复），不做假开关。

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConvenienceScreen(
    onBack: () -> Unit,
    onInterfaces: (String) -> Unit = {},
    onBlocks: () -> Unit = {},
    onLive: () -> Unit = {},
) {
    var message by remember { mutableStateOf("") }
    Scaffold(containerColor = Color.Transparent, topBar = {
        dev.yingzhou.app.ui.appearance.ZoneSubHeader(
            title = "便捷功能", subtitle = "区块编辑 · 快捷导入 · 弹幕API · 文件管理", eyebrow = "设置", onBack = onBack)
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = dev.yingzhou.app.ui.YzSpace.page, end = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp, bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (message.isNotBlank()) item {
                Text(message, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            item { SectionEditSection { message = it } }
            item { SmartImportSection(onInterfaces, onBlocks, onLive) { message = it } }
            item { DanmakuConfigSection { message = it } }
            item { FileHubSection { message = it } }
        }
    }
}

@Composable
private fun SectionEditSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val store = remember { SectionEditStore(context) }
    var page by remember { mutableStateOf(SectionCatalogs.PAGE_HOME) }
    var layout by remember(page) { mutableStateOf(store.read(page)) }
    val catalog = SectionCatalogs.catalog(page)
    val dynamicKeys = if (catalog.isEmpty()) store.seen(page) else emptyList()
    val rows: List<Pair<String, String>> = if (catalog.isNotEmpty()) {
        layout.normalized(catalog).order.map { key ->
            key to (catalog.firstOrNull { it.key == key }?.label ?: key)
        }
    } else {
        layout.dynamicOrder(dynamicKeys).map { it to it }
    }
    SettingsSection("区块编辑模式",
        description = "各页板块上下排序、隐藏/显示，立即保存；动态板块按最近出现列出") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionCatalogs.PAGES.forEach { (key, label) ->
                    dev.yingzhou.app.ui.YzChip(label, selected = page == key, onClick = { page = key })
                }
            }
            if (rows.isEmpty()) Text("这一页还没有出现过板块，先去该页逛一圈再回来编辑。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            rows.forEachIndexed { index, (key, label) ->
                val hidden = key in layout.hidden
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(label, style = MaterialTheme.typography.bodyLarge,
                            color = if (hidden) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.onSurface)
                        Text(if (hidden) "已隐藏" else "显示中",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = {
                        layout = if (catalog.isNotEmpty()) layout.move(catalog, key, -1)
                            else layout.moveDynamic(dynamicKeys, key, -1)
                        store.write(page, layout)
                    }, enabled = index > 0) {
                        dev.yingzhou.app.ui.SvgIcon("up", "上移", Modifier.size(20.dp))
                    }
                    IconButton(onClick = {
                        layout = if (catalog.isNotEmpty()) layout.move(catalog, key, 1)
                            else layout.moveDynamic(dynamicKeys, key, 1)
                        store.write(page, layout)
                    }, enabled = index < rows.lastIndex) {
                        dev.yingzhou.app.ui.SvgIcon("down", "下移", Modifier.size(20.dp))
                    }
                    Switch(checked = !hidden, onCheckedChange = {
                        layout = if (catalog.isNotEmpty()) layout.toggle(catalog, key)
                            else layout.toggleDynamic(key)
                        store.write(page, layout)
                    })
                }
            }
            OutlinedButton(onClick = {
                store.reset(page); layout = SectionLayout.EMPTY
                onMessage("已恢复默认布局")
            }, modifier = Modifier.fillMaxWidth()) { Text("恢复本页默认布局") }
        }
    }
}

@Composable
private fun SmartImportSection(
    onInterfaces: (String) -> Unit,
    onBlocks: () -> Unit,
    onLive: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SmartHit>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    fun act(hit: SmartHit) {
        when (hit.kind) {
            SmartKind.DANMAKU_API -> {
                val saved = DanmakuConfigStore(context).upsert("", hit.payload)
                onMessage(if (saved != null) "弹幕服务已保存并启用：${saved.name}" else "弹幕地址不合法")
            }
            SmartKind.MUSIC_SCRIPT -> {
                MusicStore(context).import(hit.payload, "clipboard.js")
                    .onSuccess { onMessage("音源已导入：${it.meta.name}") }
                    .onFailure { onMessage(it.message ?: "音源导入失败") }
            }
            SmartKind.MUSIC_LINK -> {
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { PluginRuntime.httpGet(hit.payload) }
                    }
                    result.onSuccess { script ->
                        MusicStore(context).import(script, hit.payload.substringAfterLast('/'))
                            .onSuccess { onMessage("音源已导入：${it.meta.name}") }
                            .onFailure { onMessage(it.message ?: "音源导入失败") }
                    }.onFailure { onMessage("下载音源失败：${it.message ?: it.javaClass.simpleName}") }
                    busy = false
                }
            }
            SmartKind.BACKUP -> {
                val bundle = dev.yingzhou.app.data.DataBackup.parse(hit.payload)
                if (bundle == null) onMessage("备份格式不正确")
                else {
                    bundle.history.forEach { AppGraph.library.upsertHistory(it) }
                    bundle.favorites.forEach { AppGraph.library.addFavorite(it) }
                    onMessage("已恢复：历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条")
                }
            }
            SmartKind.INTERFACE, SmartKind.LIVE_SOURCE -> onInterfaces(hit.payload)
            SmartKind.BOOK_SOURCE -> {
                clipboard.setText(AnnotatedString(hit.payload))
                onMessage("已复制，去「更多区块/阅读书源」粘贴导入")
                onBlocks()
            }
            SmartKind.MAGNET, SmartKind.VIDEO_LINK, SmartKind.CLOUD_SHARE, SmartKind.TG_CHANNEL -> {
                clipboard.setText(AnnotatedString(hit.payload))
                onMessage("已复制链接，去推送播放/网盘/TG 频道粘贴使用")
            }
            SmartKind.UNKNOWN -> onMessage("未识别出可导入内容")
        }
    }

    SettingsSection("快捷导入",
        description = "粘贴或读剪贴板，自动识别接口/直播/书源/音源/弹幕/磁力/网盘/备份") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(text, { text = it }, label = { Text("粘贴链接或整段文本") },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { hits = SmartImport.recognize(text) },
                    enabled = text.isNotBlank(), modifier = Modifier.weight(1f)) { Text("识别") }
                OutlinedButton(onClick = {
                    val clip = clipboard.getText()?.text.orEmpty()
                    if (clip.isBlank()) onMessage("剪贴板是空的")
                    else { text = clip; hits = SmartImport.recognize(clip) }
                }, modifier = Modifier.weight(1f)) { Text("读剪贴板识别") }
            }
            hits.forEach { hit ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(hit.kind.label, style = MaterialTheme.typography.bodyLarge)
                        Text(hit.payload.take(80), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        if (hit.note.isNotBlank()) Text(hit.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Button(onClick = { act(hit) }, enabled = !busy) { Text("导入") }
                }
            }
        }
    }
}

@Composable
private fun DanmakuConfigSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { DanmakuConfigStore(context) }
    var configs by remember { mutableStateOf(store.list()) }
    var active by remember { mutableStateOf(store.activeBase()) }
    var nameText by remember { mutableStateOf("") }
    var baseText by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun refresh() { configs = store.list(); active = store.activeBase() }

    SettingsSection("弹幕 API 配置",
        description = "多条 danmu_api 服务保存切换；粘贴分享链接可批量导入") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (configs.isEmpty()) InlineEmptyState(
                "暂无弹幕服务", "添加自部署 danmu_api 地址后，播放页自动匹配弹幕。",
                icon = dev.yingzhou.app.ui.appGlyph("danmaku"))
            configs.forEach { config ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(config.name + if (config.base == active) "（启用中）" else "",
                            style = MaterialTheme.typography.bodyLarge)
                        Text(config.base, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    if (config.base != active) OutlinedButton(onClick = {
                        store.activate(config.base); refresh(); onMessage("已切换弹幕服务：${config.name}")
                    }) { Text("启用") }
                    OutlinedButton(onClick = {
                        busy = true
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { PluginRuntime.httpGet(DanmakuConfigs.probeUrl(config.base)) }
                                    .isSuccess
                            }
                            onMessage(if (ok) "弹幕服务可达：${config.name}" else "弹幕服务探活失败：${config.name}")
                            busy = false
                        }
                    }, enabled = !busy) { Text("探活") }
                    OutlinedButton(onClick = { store.remove(config.base); refresh() }) { Text("删除") }
                }
            }
            OutlinedTextField(nameText, { nameText = it }, label = { Text("名称（可空）") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(baseText, { baseText = it },
                label = { Text("服务地址或分享链接 https://…") },
                minLines = 1, maxLines = 3, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                val bases = DanmakuConfigs.extractBases(baseText)
                if (bases.isEmpty()) { onMessage("未识别出弹幕服务地址"); return@Button }
                bases.forEachIndexed { index, base ->
                    store.upsert(if (index == 0) nameText else "", base, activate = index == 0)
                }
                refresh(); nameText = ""; baseText = ""
                onMessage("已导入 ${bases.size} 条弹幕配置，第一条已启用")
            }, enabled = baseText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("导入并启用")
            }
            DanmakuPresetPicker(onMessage) { refresh() }
        }
    }
}

@Composable
private fun FileHubSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun refresh() {
        loading = true
        scope.launch {
            entries = withContext(Dispatchers.IO) {
                val cache = FileHub.scan(context.cacheDir, inCache = true) +
                    (context.externalCacheDir?.let { FileHub.scan(it, inCache = true) } ?: emptyList())
                val data = FileHub.scan(context.filesDir, inCache = false)
                FileHub.sort(cache + data)
            }
            loading = false
        }
    }
    LaunchedEffect(Unit) { refresh() }

    val backupExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val text = dev.yingzhou.app.data.DataBackup.export(
                        AppGraph.library.history(), AppGraph.library.favorites(),
                        dev.yingzhou.app.follow.FollowStore(context).list(),
                        System.currentTimeMillis())
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                        ?: error("文件未打开")
                }.isSuccess
            }
            onMessage(if (ok) "备份文件已导出" else "备份导出失败")
        }
    }
    val backupImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val limit = dev.yingzhou.app.gapfix.BackupGuard.MAX_TEXT_CHARS
                        val out = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            require(out.size() <= limit) { "备份文件过大" }
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }
                }.getOrNull()
            }
            val bundle = text?.let { dev.yingzhou.app.data.DataBackup.parse(it) }
            if (bundle == null) onMessage("备份文件格式不正确")
            else {
                val ok = AppGraph.library.mergeImport(bundle.history, bundle.favorites)
                val follows = dev.yingzhou.app.follow.FollowStore(context).importAll(bundle.follows)
                onMessage(if (ok) "已从文件恢复：历史 ${bundle.history.size} 条 · 收藏 ${bundle.favorites.size} 条 · 追剧 $follows 条"
                    else "恢复未落盘，请重试")
            }
        }
    }

    SettingsSection("文件管理",
        description = "App 私有文件与缓存一览；缓存可清理，备份可导出/导入文件") {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("共 ${entries.size} 个文件 · ${FileHub.formatSize(FileHub.totalSize(entries))}" +
                if (loading) "（扫描中…）" else "",
                style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { refresh() }, modifier = Modifier.weight(1f)) { Text("刷新") }
                OutlinedButton(onClick = {
                    scope.launch {
                        val freed = withContext(Dispatchers.IO) {
                            var total = 0L
                            entries.filter { it.deletable }.forEach { entry ->
                                val file = File(entry.path)
                                if (file.delete()) total += entry.sizeBytes
                            }
                            total
                        }
                        onMessage("已清理缓存 ${FileHub.formatSize(freed)}"); refresh()
                    }
                }, modifier = Modifier.weight(1f)) { Text("清理缓存") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    backupExporter.launch("yingzhou-backup-${System.currentTimeMillis()}.json")
                }, modifier = Modifier.weight(1f)) { Text("导出备份文件") }
                OutlinedButton(onClick = {
                    backupImporter.launch(arrayOf("application/json", "text/plain", "*/*"))
                }, modifier = Modifier.weight(1f)) { Text("导入备份文件") }
            }
            entries.take(60).forEach { entry ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text("${entry.kind.label} · ${FileHub.formatSize(entry.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (entry.deletable) OutlinedButton(onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { File(entry.path).delete() }
                            refresh()
                        }
                    }) { Text("删除") }
                }
            }
            if (entries.size > 60) Text("仅显示前 60 个，清理缓存后刷新查看其余。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
