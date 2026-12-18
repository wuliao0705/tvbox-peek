package dev.yingzhou.app.ui.push

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.push.*
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.InlineEmptyState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPlaySheet(onDismiss: () -> Unit, onOpenPlayer: () -> Unit, onImportInterface: (String) -> Unit) {
    val vm: PushPlayViewModel = viewModel(key = "push-play")
    ModalBottomSheet(onDismissRequest = { vm.cancel(); onDismiss() },
        containerColor = pageAppearanceColor(true, MaterialTheme.colorScheme.surface), contentColor = MaterialTheme.colorScheme.onSurface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PushPlayScreen(onDismiss, onOpenPlayer, onImportInterface, vm)
    }
    DisposableEffect(vm) { onDispose { vm.cancel() } }
}

/**
 * 推送弹层（优化清单 04 补充）：固定高约屏高 92%，标题+模式行吸顶、播放钮
 * 吸底、中间滚动——五模式来回切顶栏高度不变。链接类型自动识别切模式
 * （PushRecognizer：磁力/.torrent、网盘分享域名、接口 JSON/配置、媒体直链
 * 等明显特征才切）；用户手动切过模式后不再强抢，只提示识别结果。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPlayScreen(onDismiss: () -> Unit, onOpenPlayer: () -> Unit, onImportInterface: (String) -> Unit,
    vm: PushPlayViewModel = viewModel(key = "push-play")) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var pasteError by remember { mutableStateOf("") }
    var parserMenu by remember { mutableStateOf(false) }
    // 手动切过模式即锁定：之后粘贴/输入只提示识别结果，不再自动抢模式。
    // rememberSaveable：旋转/配置重建后锁定不丢（新开推送会话才重置）。
    var manualMode by rememberSaveable { mutableStateOf(false) }
    var recognized by remember { mutableStateOf("") }
    val local = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            manualMode = true; recognized = ""; pasteError = ""
            vm.mode(PushMode.DIRECT); vm.input(uri.toString())
        }
    }
    val torrentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importTorrent(uri)
    }
    val subtitlePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.attachSubtitle(uri)
    }
    LaunchedEffect(state.opened) { if (state.opened != 0L) { vm.consumeOpened(); onDismiss(); onOpenPlayer() } }
    var clipboardHint by remember { mutableStateOf("") }
    // 打开推送时剪贴板里已有可识别链接（磁力/网盘/直链/接口）就自动填入并切模式，省一次粘贴。
    LaunchedEffect(Unit) {
        if (state.input.isBlank() && !state.busy) {
            val text = clipboard.getText()?.text.orEmpty()
            val hit = dev.yingzhou.app.push.PushRecognizer.recognize(text)
            if (hit != null) {
                if (hit.mode != state.mode) vm.mode(hit.mode)
                hit.interfaceAction?.let { vm.interfaceAction(it) }
                vm.input(hit.extracted.ifBlank { text.trim() })
                clipboardHint = "已从剪贴板填入：${hit.reason}"
            }
        }
    }
    val importing = state.mode == PushMode.INTERFACE && state.interfaceAction == InterfaceAction.IMPORT_CONFIG
    val error = state.error.ifBlank { pasteError }
    val services = vm.services
    if (parserMenu && state.mode == PushMode.PARSE) {
        ModalBottomSheet(onDismissRequest = { parserMenu = false },
            containerColor = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.72f).navigationBarsPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("选择解析服务", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp))
                    IconButton(onClick = { parserMenu = false }, modifier = Modifier.size(48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭解析服务列表", Modifier.size(20.dp))
                    }
                }
                val parserOptions = remember(services) { listOf("自动嗅探" to "") + services }
                LazyColumn(Modifier.weight(1f).selectableGroup(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(parserOptions, key = { it.second + "|" + it.first }) { (name, url) ->
                        val chosen = state.parseService == url
                        val colors = MaterialTheme.colorScheme
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (chosen) colors.primary.copy(alpha = .14f)
                                else colors.surfaceVariant.copy(alpha = .38f))
                            .border(if (chosen) 1.5.dp else 1.dp,
                                if (chosen) colors.primary else colors.outlineVariant,
                                RoundedCornerShape(14.dp))
                            .selectable(chosen, enabled = !state.busy, role = Role.RadioButton,
                                onClick = { vm.parseService(url); parserMenu = false })
                            .padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(chosen, onClick = null, enabled = !state.busy)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(name, style = MaterialTheme.typography.bodyMedium,
                                    color = if (chosen) colors.primary else colors.onSurface)
                                if (url.isNotBlank()) Text(url, style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(.92f).imePadding().navigationBarsPadding()) {
    // 可用高不足（横屏/键盘）时紧凑布局：模式说明移入滚动区，优先保输入与播放钮；
    // 紧凑与否只看可用高、五模式一致，不按模式变高。
    val compactHeight = maxHeight < 560.dp
    Column(Modifier.fillMaxSize()) {
        // 吸顶：标题栏（与各选择弹层统一 20sp 标题 + 48dp 关闭键/20dp 图标）。
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("推送播放", style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clipboardHint.ifBlank { "粘贴链接，或选择本地视频与音频" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (clipboardHint.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { vm.cancel(); onDismiss() }, modifier = Modifier.size(48.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭推送播放", Modifier.size(20.dp))
            }
        }
        // 吸顶：模式行 + 固定高说明，切模式顶栏纹丝不动。
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PushMode.entries.forEach { mode ->
                    PushModeChip(mode.label, selected = state.mode == mode,
                        onClick = { manualMode = true; vm.mode(mode); pasteError = ""; recognized = "" },
                        enabled = !state.busy)
                }
            }
            if (!compactHeight) PushModeDescription(state.mode)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        // 中间滚动区：各模式内容长短不一，只滚这里；切模式回顶部，
        // 不继承上一模式的深滚动位置。
        val contentScroll = rememberScrollState()
        LaunchedEffect(state.mode) { contentScroll.scrollTo(0) }
        Column(Modifier.weight(1f).verticalScroll(contentScroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.Start) {
        if (compactHeight) PushModeDescription(state.mode)
        PushSection("播放内容") {
        OutlinedTextField(value = state.input, onValueChange = { value ->
            vm.input(value); pasteError = ""
            // 推送识别：输入即自动判断模式（磁力/网盘/接口/直链/解析）；
            // 手动切过模式后只提示、不强抢。键入路径不提取替换（不打断编辑），
            // 主动点粘贴按钮才提取链接替换整段分享文案。
            val hit = dev.yingzhou.app.push.PushRecognizer.recognize(value)
            when {
                hit == null -> recognized = ""
                hit.mode == state.mode -> recognized = hit.reason
                manualMode -> recognized =
                    hit.reason + "（已手动选择「${state.mode.label}」，未自动切换）"
                else -> {
                    vm.mode(hit.mode)
                    hit.interfaceAction?.let { vm.interfaceAction(it) }
                    if (hit.extracted.isNotBlank() && hit.extracted != value.trim()) vm.input(hit.extracted)
                    recognized = hit.reason + "，已自动切换到「${hit.mode.label}」"
                }
            }
        },
            enabled = !state.busy, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            label = { Text(when {
                state.mode == PushMode.MAGNET -> "磁力链接"
                state.mode == PushMode.CLOUD -> "网盘分享链接或文件路径"
                importing -> "接口配置地址"
                state.mode == PushMode.INTERFACE -> "媒体 JSON 或接口地址"
                else -> "播放地址"
            }) },
            placeholder = { Text(when {
                state.mode == PushMode.MAGNET -> "magnet:?xt=urn:btih:…"
                state.mode == PushMode.CLOUD -> "粘贴阿里/夸克/115/天翼/百度/UC/123 分享链接（可带提取码），或 AList 路径如 /夸克/电影.mkv"
                importing -> "输入 HTTP(S) 配置地址"
                state.mode == PushMode.INTERFACE -> "粘贴媒体 JSON 或 ?play= 接口 URL"
                else -> "粘贴视频链接或输入播放地址"
            }) },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false, keyboardType = KeyboardType.Uri),
            isError = error.isNotBlank(),
            trailingIcon = { IconButton(onClick = {
                val text = clipboard.getText()?.text.orEmpty()
                if (text.isBlank()) pasteError = "剪贴板中没有文本，可直接输入地址或选择本地文件"
                else {
                    vm.input(text); pasteError = ""
                    val hit = dev.yingzhou.app.push.PushRecognizer.recognize(text)
                    when {
                        hit == null -> recognized = ""
                        hit.mode == state.mode -> {
                            if (hit.extracted.isNotBlank()) vm.input(hit.extracted)
                            recognized = hit.reason
                        }
                        manualMode -> recognized =
                            hit.reason + "（已手动选择「${state.mode.label}」，未自动切换）"
                        else -> {
                            vm.mode(hit.mode)
                            if (hit.extracted.isNotBlank()) vm.input(hit.extracted)
                            recognized = hit.reason + "，已自动切换到「${hit.mode.label}」"
                        }
                    }
                }
            }, enabled = !state.busy, modifier = Modifier.size(48.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("paste"), "从剪贴板粘贴", Modifier.size(22.dp))
            } })
        if (recognized.isNotBlank()) Text(recognized, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary)
        // 次级区：本地文件/字幕收成一排紧凑双钮，不每模式各占整行。
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                runCatching { local.launch(arrayOf("video/*", "audio/*")) }
                    .onFailure { pasteError = "无法打开文件选择器，请改为粘贴播放地址" }
            }, enabled = !state.busy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .semantics { contentDescription = "选择本地视频或音频" },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("folder"), null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text("本地音视频", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = {
                runCatching { subtitlePicker.launch(arrayOf("*/*")) }
                    .onFailure { pasteError = "无法打开文件选择器" }
            }, enabled = !state.busy,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .semantics { contentDescription = if (state.subtitleUri.isBlank())
                        "附加同目录字幕（可选，srt/ass/vtt）" else "已附加字幕，点击更换" },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("subtitle"), null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (state.subtitleUri.isBlank()) "附加字幕" else "字幕已附加",
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (state.mode == PushMode.MAGNET) {
            if (state.input.isNotBlank() && !state.input.startsWith("torrent-file:") &&
                state.input.substringBefore('?').substringBefore('#')
                    .lowercase().endsWith(".torrent")) {
                Text("这是 .torrent 种子地址/文件：请点下方按钮导入本地种子文件；" +
                    "磁力链接则可直接点「获取文件列表」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary)
            }
            OutlinedButton(onClick = {
                runCatching { torrentPicker.launch(arrayOf("*/*")) }
                    .onFailure { pasteError = "无法打开文件选择器" }
            }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("upload"), null, Modifier.size(22.dp))
                    Text(if (state.torrentName.isBlank()) "导入 .torrent 种子文件"
                        else "已导入种子：${state.torrentName}", Modifier.weight(1f))
                }
            }
        }
        }
        if (state.mode == PushMode.INTERFACE) {
            PushSection("接口用途") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PushModeChip("读取媒体 JSON", selected = state.interfaceAction == InterfaceAction.MEDIA_JSON,
                        onClick = { vm.interfaceAction(InterfaceAction.MEDIA_JSON); pasteError = "" },
                        enabled = !state.busy)
                    PushModeChip("导入配置", selected = importing,
                        onClick = { vm.interfaceAction(InterfaceAction.IMPORT_CONFIG); pasteError = "" },
                        enabled = !state.busy)
                }
                Text(if (importing) "将打开接口管理并填入此地址，继续确认导入。"
                    else "支持 playerContent 媒体 JSON；订阅配置请切换至“导入配置”。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.mode == PushMode.CLOUD) {
            var configOpen by remember { mutableStateOf(false) }
            var configText by remember { mutableStateOf("") }
            var configResult by remember { mutableStateOf("") }
            PushSection("网盘一键配置") {
                Text(if (state.cloudConfigured.isBlank())
                        "尚未配置。点下方按钮粘贴配置 JSON，AList 里挂的各家网盘即可统一观看。"
                    else "已配置：${state.cloudConfigured}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { configOpen = true }, enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("一键配置网盘", modifier = Modifier.fillMaxWidth())
                }
                if (configResult.isNotBlank()) Text(configResult,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (configOpen) {
                AlertDialog(onDismissRequest = { configOpen = false },
                    title = { Text("一键配置网盘") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("粘贴配置 JSON，如 {\"alist_server\":\"http://192.168.1.2:5244\",\"alist_token\":\"…\"}；" +
                                "也支持 aliyun_refresh_token、quark_cookie、pan115_cookie、webdav_server 等键名。凭据只存本机。",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(value = configText, onValueChange = { configText = it },
                                label = { Text("配置 JSON") }, minLines = 3, maxLines = 6,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            configResult = vm.importCloudConfig(configText)
                            if (configResult.startsWith("已配置")) { configOpen = false; configText = "" }
                        }) { Text("保存配置") }
                    },
                    dismissButton = {
                        TextButton(onClick = { configOpen = false }) { Text("取消") }
                    })
            }
        }
        if (state.mode == PushMode.PARSE) {
            PushSection("解析服务") {
                Box(Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { parserMenu = true }, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (state.parseService.isBlank()) "自动嗅探 · 选择解析服务"
                            else services.firstOrNull { it.second == state.parseService }?.first ?: "自定义解析服务",
                            modifier = Modifier.fillMaxWidth())
                    }

                }
                if (services.isEmpty()) InlineEmptyState(
                    "暂无预设解析服务", "可直接用自动嗅探，或在下方填写服务地址。",
                    icon = dev.yingzhou.app.ui.appGlyph("link"))
                OutlinedTextField(value = state.parseService, onValueChange = vm::parseService,
                    label = { Text("服务地址（可选）") },
                    supportingText = { Text("支持 {url} 占位符，留空使用自动嗅探。") },
                    enabled = !state.busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            }
        }
        if (state.mode == PushMode.MAGNET) {
            PushSection("磁力缓存") {
                Text("已缓存 ${state.cacheEntries} 个种子 · " +
                    dev.yingzhou.app.push.TorrentCacheManager.formatBytes(state.cacheBytes) +
                    "。下载完成后保留缓存，重开同一资源可续播；超配额自动淘汰最久未用的。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { vm.clearCache() }, enabled = !state.busy && state.cacheEntries > 0,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("清理磁力缓存（不删正在播放的）", modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (state.mode == PushMode.CLOUD) {
            val share = dev.yingzhou.app.cloudpan.CloudPanLinkParser.parse(state.input)
            if (share != null) {
                PushSection("转存引导 · ${share.provider.label}") {
                    dev.yingzhou.app.cloudpan.CloudPanTransferGuide.steps(
                        share,
                        providerConfigured = share.provider.label in state.cloudConfigured,
                        alistConfigured = "AList" in state.cloudConfigured,
                    ).forEach { step ->
                        Text(step, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = {
                        val url = dev.yingzhou.app.cloudpan.CloudPanLinkParser.urlWithExtractCode(share)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { pasteError = "无法打开分享链接，请复制到浏览器打开" }
                    }, enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("打开分享链接转存", modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        if (state.files.isNotEmpty()) {
            PushSection("选择播放文件 · ${state.files.size} 项") {
                    Column(Modifier.selectableGroup()) {
                        state.files.forEachIndexed { index, file ->
                            if (index > 0) Spacer(Modifier.height(8.dp))
                            val fileChosen = file.index == state.selected
                            Row(Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (fileChosen) MaterialTheme.colorScheme.primary.copy(alpha = .14f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .38f))
                                .border(if (fileChosen) 1.5.dp else 1.dp,
                                    if (fileChosen) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(14.dp))
                                .selectable(selected = fileChosen,
                                enabled = !state.busy, role = Role.RadioButton, onClick = { vm.select(file.index) })
                                .heightIn(min = 64.dp).padding(start = 4.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                    RadioButton(file.index == state.selected, onClick = null, enabled = !state.busy)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(file.name.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium)
                                    Text(dev.yingzhou.app.push.TorrentCacheManager.formatBytes(file.size), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
            }
        } else if (state.mode == PushMode.MAGNET && !state.busy && error.isBlank()) {
            PushSection("媒体文件") {
                Text("尚无文件列表。输入磁力链接后，点击“获取文件列表”。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
        // 吸底：状态/错误/取消/播放常驻，切模式不跳。
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.progress.isNotBlank()) Text(state.progress, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (error.isNotBlank()) Surface(color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().heightIn(max = 128.dp)
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("未能继续", style = MaterialTheme.typography.titleSmall)
                    Text(error, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Text("请检查输入或切换播放方式后重试。", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.input.isBlank() && !state.busy && error.isBlank()) {
                Text("还没有播放内容，请粘贴地址或选择本地文件。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.busy) OutlinedButton(onClick = vm::cancel,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(16.dp)) {
                Text("取消解析或下载", modifier = Modifier.fillMaxWidth())
            }
            Button(onClick = {
                pasteError = ""
                if (importing) {
                    val value = state.input.trim()
                    if (runCatching { PushPayloadCodec.validateUrl(value) }.isSuccess && value.startsWith("http")) {
                        vm.cancel(); onDismiss(); onImportInterface(value)
                    } else pasteError = "请输入 HTTP(S) 接口配置地址"
                } else vm.play()
            }, enabled = !state.busy && state.input.isNotBlank() &&
                (state.mode != PushMode.MAGNET || state.files.isEmpty() || state.selected >= 0),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(16.dp)) {
                Text(when {
                    importing -> "前往接口管理"
                    state.mode == PushMode.MAGNET && state.files.isEmpty() -> "获取文件列表"
                    state.mode == PushMode.MAGNET && state.selected < 0 -> "选择文件后播放"
                    state.mode == PushMode.CLOUD && state.files.isNotEmpty() && state.selected < 0 -> "选择文件后播放"
                    state.mode == PushMode.CLOUD && state.files.isEmpty() -> "打开网盘"
                    else -> "播放"
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    }
}

/** 模式说明：恒预留两行（minLines=2），字体放大时五模式同高不跳。 */
@Composable
private fun PushModeDescription(mode: PushMode) {
    Text(when (mode) {
        PushMode.DIRECT -> "直接播放媒体链接，也支持选择本地文件。"
        PushMode.PARSE -> "先解析页面或链接，再交给播放器。"
        PushMode.INTERFACE -> "读取媒体信息，或将配置地址导入接口管理。"
        PushMode.MAGNET -> "粘贴磁力或导入 .torrent，选文件后边下边播；同目录字幕自动匹配。"
        PushMode.CLOUD -> "粘贴网盘分享自动识别；配置 AList/WebDAV 后粘贴文件路径观看。"
    }, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/**
 * 模式胶囊：选中/未选中同形（夜航船头形），只变填充与描边——
 * 切模式时胶囊不换形、不跳位（优化清单 04 补充）。
 */
@Composable
private fun PushModeChip(label: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = 48.dp)
        .alpha(if (enabled) 1f else .55f)
        .clip(YzShape.prowControl)
        .background(if (selected) colors.primary else colors.surfaceVariant.copy(alpha = .38f))
        .border(1.dp, if (selected) colors.primary else colors.outlineVariant, YzShape.prowControl)
        .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Keep mode, source, service and execution controls in readable functional groups. */
@Composable
private fun PushSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
            .background(colors.surfaceVariant.copy(alpha = .30f))
            .border(1.dp, colors.outlineVariant.copy(alpha = .45f),
                RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        content()
    }
}
