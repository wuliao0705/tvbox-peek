package dev.yingzhou.app.ui.push

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.push.*
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzGlassCard
import dev.yingzhou.app.ui.YzHairline
import dev.yingzhou.app.ui.YzIconButton
import dev.yingzhou.app.ui.YzPrimaryButton
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzTonalButton
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedBrush
import dev.yingzhou.app.ui.yzSelectedEdgeBrush

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPlaySheet(onDismiss: () -> Unit, onImportInterface: (String) -> Unit) {
    val vm: PushPlayViewModel = viewModel(key = "push-play")
    // 2026-12-26 哥哥录屏：面板会一直跳来跳去。根因是弹层
    // 拖拽手势与中间滚动区的嵌套滚动打架——在内容区上下滑，
    // 整块面板被拖下去又弹回。推送是定高工作面板，关掉弹层
    // 手势（关闭走右上关闭键/点遮罩/返回），面板纹丝不动。
    ModalBottomSheet(onDismissRequest = { vm.cancel(); onDismiss() },
        shape = YzShape.prowSheet, sheetGesturesEnabled = false,
        containerColor = pageAppearanceColor(true, MaterialTheme.colorScheme.surface), contentColor = MaterialTheme.colorScheme.onSurface,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        PushPlayScreen(onDismiss, onImportInterface, vm)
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
fun PushPlayScreen(onDismiss: () -> Unit, onImportInterface: (String) -> Unit,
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
    // opened 表示已交给 PushPlayback 播放，这里只收起弹层。
    LaunchedEffect(state.opened) { if (state.opened != 0L) { vm.consumeOpened(); onDismiss() } }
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
            shape = YzShape.prowSheet, sheetGesturesEnabled = false,
            containerColor = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.72f).navigationBarsPadding()
                .padding(horizontal = YzSpace.page)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    YzWakeMark(height = 22.dp)
                    Column(Modifier.weight(1f)) {
                        Text("选择解析服务", style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                        Text("当前：${services.firstOrNull { it.second == state.parseService }?.first ?: "自动嗅探"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    YzIconButton("close", "关闭解析服务列表", { parserMenu = false })
                }
                YzHairline()
                val parserOptions = remember(services) { listOf("自动嗅探" to "") + services }
                LazyColumn(Modifier.weight(1f).selectableGroup(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(parserOptions, key = { it.second + "|" + it.first }) { (name, url) ->
                        val chosen = state.parseService == url
                        val colors = MaterialTheme.colorScheme
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .alpha(if (state.busy) .55f else 1f)
                            .then(if (chosen) Modifier.shadow(YzElevation.selected,
                                YzShape.prowControl, clip = false,
                                ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                                spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
                            .clip(YzShape.prowControl)
                            .background(if (chosen) Brush.linearGradient(listOf(
                                    colors.primaryContainer.copy(alpha = .92f),
                                    colors.primaryContainer.copy(alpha = .55f)))
                                else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                            .border(1.dp, if (chosen) yzSelectedEdgeBrush(colors.primary)
                                else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                                    colors.outlineVariant), YzShape.prowControl)
                            .selectable(chosen, enabled = !state.busy, role = Role.RadioButton,
                                onClick = { vm.parseService(url); parserMenu = false })
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            // 选中座代替裸 RadioButton：勾在船头小座里，与选集同形。
                            Box(Modifier.size(36.dp).clip(YzShape.prowBadge)
                                .background(if (chosen) yzSelectedBrush(colors.primary)
                                    else androidx.compose.ui.graphics.SolidColor(colors.surfaceContainerHigh.copy(alpha = .7f))),
                                contentAlignment = Alignment.Center) {
                                if (chosen) Icon(dev.yingzhou.app.ui.appGlyph("check"), null,
                                    Modifier.size(18.dp), tint = colors.onPrimary)
                                else Icon(dev.yingzhou.app.ui.appGlyph("link"), null,
                                    Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                                    color = if (chosen) colors.primary else colors.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (url.isNotBlank()) Text(url, style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis)
                            }
                            if (chosen) Text("当前", style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold, color = colors.primary, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
        // 定高不随键盘缩放：imePadding 只加在吸底区（见下），外层
    // 高度恒定，compactHeight 不因键盘开合来回切、说明区不跳位。
    BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(.92f).navigationBarsPadding()) {
    // 可用高不足（横屏/键盘）时紧凑布局：模式说明移入滚动区，优先保输入与播放钮；
    // 紧凑与否只看可用高、五模式一致，不按模式变高。
    val compactHeight = maxHeight < 560.dp
    val sheetMaxWidth = maxWidth
    // 内页重设53：横屏/宽屏内容居中限宽，不整宽拉伸；五模式一排。
    Column(Modifier.widthIn(max = pushContentMaxWidthDp(
            sheetMaxWidth.value.toInt()).dp)
        .fillMaxHeight().align(Alignment.TopCenter)) {
        // 吸顶：标题栏（与各选择弹层统一 20sp 标题 + 48dp 关闭键/20dp 图标）。
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .padding(start = YzSpace.page, end = 10.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            YzWakeMark(height = 26.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("推送播放", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(clipboardHint.ifBlank { "粘贴链接，或选择本地视频与音频" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (clipboardHint.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            YzIconButton("close", "关闭推送播放", { vm.cancel(); onDismiss() })
        }
        // 吸顶：模式行 + 固定高说明，切模式顶栏纹丝不动。
        Column(Modifier.fillMaxWidth().padding(horizontal = YzSpace.page, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 模式瓷砖宫格（大升级骨架）：五模式 3+2 一屏看全，不再横滑 chips 找模式。
            Column(Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
                pushModeRowsForWidth(PushMode.entries,
                    sheetMaxWidth.value.toInt()).forEach { rowModes ->
                    Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
                        rowModes.forEach { mode ->
                            PushModeTile(mode.label, selected = state.mode == mode,
                                enabled = !state.busy,
                                icon = when (mode) {
                                    PushMode.DIRECT -> "play"
                                    PushMode.PARSE -> "link"
                                    PushMode.INTERFACE -> "interfaces"
                                    PushMode.MAGNET -> "download"
                                    PushMode.CLOUD -> "cloud-sync"
                                },
                                modifier = Modifier.weight(1f),
                                onClick = { manualMode = true; vm.mode(mode)
                                    pasteError = ""; recognized = "" })
                        }
                        repeat(pushModeRowSize(sheetMaxWidth.value.toInt())
                            - rowModes.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (!compactHeight) PushModeDescription(state.mode)
        }
        YzHairline(Modifier.padding(horizontal = YzSpace.page))
        // 中间滚动区：各模式内容长短不一，只滚这里；切模式回顶部，
        // 不继承上一模式的深滚动位置。
        val contentScroll = rememberScrollState()
        LaunchedEffect(state.mode) { contentScroll.scrollTo(0) }
        Column(Modifier.weight(1f).verticalScroll(contentScroll)
            .padding(horizontal = YzSpace.page, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(YzSpace.cardGap), horizontalAlignment = Alignment.Start) {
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
            shape = YzShape.prowControl,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f),
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .75f),
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f),
                focusedBorderColor = MaterialTheme.colorScheme.primary),
            label = { Text(when {
                state.mode == PushMode.MAGNET -> "磁力 / 电驴链接"
                state.mode == PushMode.CLOUD -> "网盘分享链接或文件路径"
                importing -> "接口配置地址"
                state.mode == PushMode.INTERFACE -> "媒体 JSON 或接口地址"
                else -> "播放地址"
            }) },
            placeholder = { Text(when {
                state.mode == PushMode.MAGNET -> "magnet:?xt=urn:btih:… 或 ed2k://|file|…"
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
        if (recognized.isNotBlank()) {
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxWidth().clip(YzShape.prowBadge)
                .background(colors.primaryContainer.copy(alpha = .65f))
                .border(1.dp, yzSelectedEdgeBrush(colors.primary), YzShape.prowBadge)
                .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), null,
                    Modifier.size(16.dp), tint = colors.primary)
                Text(recognized, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium, color = colors.onPrimaryContainer,
                    modifier = Modifier.weight(1f))
            }
        }
        // 次级区：本地文件/字幕收成一排紧凑双钮，不每模式各占整行。
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(YzSpace.itemGap)) {
            YzTonalButton("本地音视频", onClick = {
                runCatching { local.launch(arrayOf("video/*", "audio/*")) }
                    .onFailure { pasteError = "无法打开文件选择器，请改为粘贴播放地址" }
            }, modifier = Modifier.weight(1f)
                .semantics { contentDescription = "选择本地视频或音频" },
                enabled = !state.busy, icon = "folder")
            // 字幕已附加时图标换勾：状态不只靠文字。
            YzTonalButton(if (state.subtitleUri.isBlank()) "附加字幕" else "字幕已附加",
                onClick = {
                    runCatching { subtitlePicker.launch(arrayOf("*/*")) }
                        .onFailure { pasteError = "无法打开文件选择器" }
                }, modifier = Modifier.weight(1f)
                    .semantics { contentDescription = if (state.subtitleUri.isBlank())
                        "附加同目录字幕（可选，srt/ass/vtt）" else "已附加字幕，点击更换" },
                enabled = !state.busy,
                icon = if (state.subtitleUri.isBlank()) "subtitle" else "check")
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
            YzTonalButton(
                if (state.torrentName.isBlank()) "导入 .torrent 种子文件"
                else "已导入种子：${state.torrentName}",
                onClick = {
                    runCatching { torrentPicker.launch(arrayOf("*/*")) }
                        .onFailure { pasteError = "无法打开文件选择器" }
                }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy,
                icon = if (state.torrentName.isBlank()) "upload" else "check")
        }
        }
        if (state.mode == PushMode.INTERFACE) {
            PushSection("接口用途") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YzChip(if (state.interfaceAction == InterfaceAction.MEDIA_JSON)
                        "✓ 读取媒体 JSON" else "读取媒体 JSON",
                        selected = state.interfaceAction == InterfaceAction.MEDIA_JSON,
                        onClick = { vm.interfaceAction(InterfaceAction.MEDIA_JSON); pasteError = "" },
                        enabled = !state.busy)
                    YzChip(if (importing) "✓ 导入配置" else "导入配置", selected = importing,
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
                YzTonalButton("一键配置网盘", onClick = { configOpen = true },
                    modifier = Modifier.fillMaxWidth(), enabled = !state.busy, icon = "cloud-sync")
                if (configResult.isNotBlank()) Text(configResult,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (configOpen) {
                dev.yingzhou.app.ui.YzConfirmDialog(
                    title = "一键配置网盘", body = "",
                    confirmLabel = "保存配置",
                    confirmEnabled = configText.isNotBlank(),
                    onConfirm = {
                        configResult = vm.importCloudConfig(configText)
                        if (configResult.startsWith("已配置")) { configOpen = false; configText = "" }
                    },
                    onDismiss = { configOpen = false },
                    extraContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("粘贴配置 JSON，如 {\"alist_server\":\"http://192.168.1.2:5244\",\"alist_token\":\"…\"}；" +
                                "也支持 aliyun_refresh_token、quark_cookie、pan115_cookie、webdav_server 等键名。凭据只存本机。",
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(value = configText, onValueChange = { configText = it },
                                label = { Text("配置 JSON") }, minLines = 3, maxLines = 6,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                        }
                    })
            }
        }
        if (state.mode == PushMode.PARSE) {
            PushSection("解析服务") {
                Box(Modifier.fillMaxWidth()) {
                    YzTonalButton(
                        if (state.parseService.isBlank()) "自动嗅探 · 选择解析服务"
                        else services.firstOrNull { it.second == state.parseService }?.first ?: "自定义解析服务",
                        onClick = { parserMenu = true },
                        modifier = Modifier.fillMaxWidth(), enabled = !state.busy, icon = "link")

                }
                if (services.isEmpty()) InlineEmptyState(
                    "暂无预设解析服务", "可直接用自动嗅探，或在下方填写服务地址。",
                    icon = dev.yingzhou.app.ui.appGlyph("link"))
                OutlinedTextField(value = state.parseService, onValueChange = vm::parseService,
                    shape = YzShape.prowControl,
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
                YzTonalButton("清理磁力缓存（不删正在播放的）", onClick = { vm.clearCache() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.busy && state.cacheEntries > 0, icon = "delete")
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
                    ).forEachIndexed { stepIndex, step ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top) {
                            dev.yingzhou.app.ui.YzIndexBadge(stepIndex + 1)
                            Text(step, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f).padding(top = 3.dp))
                        }
                    }
                    YzTonalButton("打开分享链接转存", onClick = {
                        val url = dev.yingzhou.app.cloudpan.CloudPanLinkParser.urlWithExtractCode(share)
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { pasteError = "无法打开分享链接，请复制到浏览器打开" }
                    }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy, icon = "external")
                }
            }
        }
        if (state.files.isNotEmpty()) {
            PushSection("选择播放文件 · ${state.files.size} 项") {
                    Column(Modifier.selectableGroup()) {
                        state.files.forEachIndexed { index, file ->
                            if (index > 0) Spacer(Modifier.height(8.dp))
                            val fileChosen = file.index == state.selected
                            val colors = MaterialTheme.colorScheme
                            Row(Modifier.fillMaxWidth()
                                .alpha(if (state.busy) .55f else 1f)
                                .then(if (fileChosen) Modifier.shadow(YzElevation.selected,
                                    YzShape.prowControl, clip = false,
                                    ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                                    spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
                                .clip(YzShape.prowControl)
                                .background(if (fileChosen) Brush.linearGradient(listOf(
                                        colors.primaryContainer.copy(alpha = .92f),
                                        colors.primaryContainer.copy(alpha = .55f)))
                                    else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                                .border(1.dp, if (fileChosen) yzSelectedEdgeBrush(colors.primary)
                                    else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                                        colors.outlineVariant), YzShape.prowControl)
                                .selectable(selected = fileChosen,
                                enabled = !state.busy, role = Role.RadioButton, onClick = { vm.select(file.index) })
                                .heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(38.dp).clip(YzShape.prowBadge)
                                    .background(if (fileChosen) yzSelectedBrush(colors.primary)
                                        else androidx.compose.ui.graphics.SolidColor(colors.surfaceContainerHigh.copy(alpha = .7f))),
                                    contentAlignment = Alignment.Center) {
                                    Icon(dev.yingzhou.app.ui.appGlyph(
                                        if (fileChosen) "check" else "film"), null,
                                        Modifier.size(18.dp),
                                        tint = if (fileChosen) colors.onPrimary
                                            else colors.onSurfaceVariant)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(file.name.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = if (fileChosen) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(dev.yingzhou.app.push.TorrentCacheManager.formatBytes(file.size) +
                                        if (fileChosen) " · 已选" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (fileChosen) colors.primary
                                            else colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
            }
        } else if ((state.mode == PushMode.MAGNET ||
                state.mode == PushMode.CLOUD) && !state.busy &&
                error.isBlank()) {
            PushSection("媒体文件") {
                Text(if (state.mode == PushMode.CLOUD)
                        "尚无文件列表。粘贴网盘分享后，点击“打开网盘”。"
                    else "尚无文件列表。输入磁力链接后，点击“获取文件列表”。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        YzHairline(Modifier.padding(horizontal = YzSpace.page))
        // 吸底：状态/错误/取消/播放常驻，切模式不跳。
        Column(Modifier.fillMaxWidth().imePadding()
            .padding(horizontal = YzSpace.page, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 状态槽恒预留一行高：busy/进度文案来去时吸底区高度
            // 不变，播放钮不上下跳。
            Box(Modifier.fillMaxWidth().heightIn(min = 20.dp),
                contentAlignment = Alignment.CenterStart) {
                if (state.busy) LinearProgressIndicator(
                    Modifier.fillMaxWidth().align(Alignment.TopStart))
                if (state.progress.isNotBlank()) Text(state.progress,
                    style = MaterialTheme.typography.bodySmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (error.isNotBlank()) Surface(color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer, shape = YzShape.prowCard,
                border = androidx.compose.foundation.BorderStroke(1.dp,
                    MaterialTheme.colorScheme.error.copy(alpha = .35f))) {
                Column(Modifier.fillMaxWidth().heightIn(max = 128.dp)
                    .verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("alert"), null,
                            Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
                        Text("未能继续", style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold)
                    }
                    Text(error, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Text("请检查输入或切换播放方式后重试。", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (state.input.isBlank() && !state.busy && error.isBlank()) {
                Text("还没有播放内容，请粘贴地址或选择本地文件。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state.busy) YzTonalButton("取消解析或下载", onClick = vm::cancel,
                modifier = Modifier.fillMaxWidth(), icon = "stop")
            YzPrimaryButton(
                label = when {
                    importing -> "前往接口管理"
                    state.mode == PushMode.MAGNET && state.files.isEmpty() -> "获取文件列表"
                    state.mode == PushMode.MAGNET && state.selected < 0 -> "选择文件后播放"
                    state.mode == PushMode.CLOUD && state.files.isNotEmpty() && state.selected < 0 -> "选择文件后播放"
                    state.mode == PushMode.CLOUD && state.files.isEmpty() -> "打开网盘"
                    else -> "播放"
                },
                onClick = {
                pasteError = ""
                if (importing) {
                    val value = state.input.trim()
                    if (runCatching { PushPayloadCodec.validateUrl(value) }.isSuccess && value.startsWith("http")) {
                        vm.cancel(); onDismiss(); onImportInterface(value)
                    } else pasteError = "请输入 HTTP(S) 接口配置地址"
                } else vm.play()
            },
                // 网盘已出文件列表未选文件时与磁力同门控：文案说「选择文件后播放」
                // 就必须真的不可点（旧版只门控磁力，网盘态是能点的假键）。
                enabled = !state.busy && state.input.isNotBlank() &&
                    (state.mode != PushMode.MAGNET || state.files.isEmpty() || state.selected >= 0) &&
                    (state.mode != PushMode.CLOUD || state.files.isEmpty() || state.selected >= 0),
                modifier = Modifier.fillMaxWidth(),
                icon = when {
                    importing -> "interfaces"
                    state.mode == PushMode.MAGNET && state.files.isEmpty() -> "list"
                    state.mode == PushMode.CLOUD && state.files.isEmpty() -> "cloud-sync"
                    else -> "play"
                },
                trailingIcon = if (importing) "chevron" else null)
        }
    }
    }
}

/**
 * 模式说明：玻璃小窗 + 信息座，恒预留两行（minLines=2），
 * 字体放大时五模式同高不跳。
 */
@Composable
private fun PushModeDescription(mode: PushMode) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()
        .clip(YzShape.prowControl)
        .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
        .border(1.dp, yzEdgeBrush(LocalThemeDark.current, colors.primary,
            colors.outlineVariant), YzShape.prowControl)
        .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        Box(Modifier.size(32.dp).clip(YzShape.prowBadge)
            .background(colors.primaryContainer.copy(alpha = .75f)),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("info"), null,
                Modifier.size(16.dp), tint = colors.primary)
        }
        Text(when (mode) {
            PushMode.DIRECT -> "直接播放媒体链接，也支持选择本地文件。"
            PushMode.PARSE -> "先解析页面或链接，再交给播放器。"
            PushMode.INTERFACE -> "读取媒体信息，或将配置地址导入接口管理。"
            PushMode.MAGNET -> "粘贴磁力、电驴 ed2k 或导入 .torrent，选文件后边下边播；同目录字幕自动匹配。"
            PushMode.CLOUD -> "粘贴网盘分享自动识别；配置 AList/WebDAV 后粘贴文件路径观看。"
        }, style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
    }
}

/**
 * 推送分区：全 App 玻璃卡 + 水痕锚点标题（旧版 surfaceVariant 灰块自绘一套）。
 * 模式/来源/服务/执行控件按功能分组，标题层级与设置分组同口径。
 */
@Composable
private fun PushSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    YzGlassCard(Modifier.fillMaxWidth(), contentPadding = YzSpace.cardPadding) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                YzWakeMark(height = 18.dp)
                Text(title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            YzHairline()
            content()
        }
    }
}

/** 推送模式瓷砖：图标座+模式名，选中实心+✓（53），触控高 68dp。 */
@Composable
private fun PushModeTile(label: String, selected: Boolean, enabled: Boolean,
    icon: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.heightIn(min = 68.dp)
        .alpha(if (enabled) 1f else .55f)
        .clip(YzShape.prowControl)
        // 内页重设53：选中实心主色面 + ✓ + onPrimary 字。
        .background(if (selected)
                androidx.compose.ui.graphics.SolidColor(colors.primary)
            else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
        .border(1.dp, if (selected) yzSelectedEdgeBrush(colors.primary)
            else yzEdgeBrush(LocalThemeDark.current, colors.primary,
                colors.outlineVariant), YzShape.prowControl)
        .selectable(selected, enabled = enabled, role = Role.RadioButton,
            onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph(icon), null, Modifier.size(20.dp),
                tint = if (selected) colors.onPrimary
                    else colors.onSurfaceVariant)
            if (selected) Text("✓",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold, color = colors.onPrimary)
        }
        Text(label, style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
