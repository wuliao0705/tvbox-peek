package dev.yingzhou.app.ui.push

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.push.*
import dev.yingzhou.app.ui.appearance.pageAppearanceColor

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PushPlayScreen(onDismiss: () -> Unit, onOpenPlayer: () -> Unit, onImportInterface: (String) -> Unit,
    vm: PushPlayViewModel = viewModel(key = "push-play")) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var pasteError by remember { mutableStateOf("") }
    var parserMenu by remember { mutableStateOf(false) }
    val local = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            vm.mode(PushMode.DIRECT); vm.input(uri.toString())
        }
    }
    LaunchedEffect(state.opened) { if (state.opened != 0L) { vm.consumeOpened(); onDismiss(); onOpenPlayer() } }
    val importing = state.mode == PushMode.INTERFACE && state.interfaceAction == InterfaceAction.IMPORT_CONFIG
    val error = state.error.ifBlank { pasteError }
    val services = vm.services
    if (parserMenu && state.mode == PushMode.PARSE) {
        ModalBottomSheet(onDismissRequest = { parserMenu = false },
            containerColor = pageAppearanceColor(true, MaterialTheme.colorScheme.surface),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.72f).navigationBarsPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("选择解析服务", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { parserMenu = false }, modifier = Modifier.size(48.dp)) {
                        Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭解析服务列表")
                    }
                }
                LazyColumn(Modifier.weight(1f).selectableGroup(), contentPadding = PaddingValues(bottom = 12.dp)) {
                    items(listOf("自动嗅探" to "") + services) { (name, url) ->
                        val chosen = state.parseService == url
                        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .background(if (chosen) MaterialTheme.colorScheme.primary.copy(alpha = .10f) else Color.Transparent, RoundedCornerShape(8.dp))
                            .selectable(chosen, enabled = !state.busy, role = Role.RadioButton,
                                onClick = { vm.parseService(url); parserMenu = false })
                            .padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(chosen, onClick = null, enabled = !state.busy)
                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                Text(name, style = MaterialTheme.typography.bodyMedium,
                                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                                if (url.isNotBlank()) Text(url, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .25f))
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
        .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.Start) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("推送播放", style = MaterialTheme.typography.titleLarge)
                Text("粘贴链接，或选择本地视频与音频", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { vm.cancel(); onDismiss() }, modifier = Modifier.size(48.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭推送播放", Modifier.size(22.dp))
            }
        }
        PushSection("播放方式") {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PushMode.entries.forEach { mode ->
                    FilterChip(selected = state.mode == mode, onClick = { vm.mode(mode); pasteError = "" },
                        enabled = !state.busy, label = { Text(mode.label) },
                        modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            Text(when (state.mode) {
                PushMode.DIRECT -> "直接播放媒体链接，也支持选择本地文件。"
                PushMode.PARSE -> "先解析页面或链接，再交给播放器。"
                PushMode.INTERFACE -> "读取媒体信息，或将配置地址导入接口管理。"
                PushMode.MAGNET -> "获取磁力文件列表后，选择要播放的媒体。"
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PushSection("播放内容") {
        OutlinedTextField(value = state.input, onValueChange = { vm.input(it); pasteError = "" },
            enabled = !state.busy, modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5,
            label = { Text(when {
                state.mode == PushMode.MAGNET -> "磁力链接"
                importing -> "接口配置地址"
                state.mode == PushMode.INTERFACE -> "媒体 JSON 或接口地址"
                else -> "播放地址"
            }) },
            placeholder = { Text(when {
                state.mode == PushMode.MAGNET -> "magnet:?xt=urn:btih:…"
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
                else { vm.input(text); pasteError = "" }
            }, enabled = !state.busy, modifier = Modifier.size(48.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("paste"), "从剪贴板粘贴", Modifier.size(22.dp))
            } })
        OutlinedButton(onClick = {
            runCatching { local.launch(arrayOf("video/*", "audio/*")) }
                .onFailure { pasteError = "无法打开文件选择器，请改为粘贴播放地址" }
        }, enabled = !state.busy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(dev.yingzhou.app.ui.appGlyph("folder"), null, Modifier.size(22.dp))
                Text("选择本地视频或音频", Modifier.weight(1f))
            }
        }
        }
        if (state.mode == PushMode.INTERFACE) {
            PushSection("接口用途") {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = state.interfaceAction == InterfaceAction.MEDIA_JSON,
                        onClick = { vm.interfaceAction(InterfaceAction.MEDIA_JSON); pasteError = "" },
                        label = { Text("读取媒体 JSON") }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp))
                    FilterChip(selected = importing,
                        onClick = { vm.interfaceAction(InterfaceAction.IMPORT_CONFIG); pasteError = "" },
                        label = { Text("导入配置") }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp))
                }
                Text(if (importing) "将打开接口管理并填入此地址，继续确认导入。"
                    else "支持 playerContent 媒体 JSON；订阅配置请切换至“导入配置”。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                if (services.isEmpty()) Text("暂无预设服务，可使用自动嗅探或填写服务地址。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(value = state.parseService, onValueChange = vm::parseService,
                    label = { Text("服务地址（可选）") },
                    supportingText = { Text("支持 {url} 占位符，留空使用自动嗅探。") },
                    enabled = !state.busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            }
        }
        if (state.files.isNotEmpty()) {
            PushSection("选择播放文件 · ${state.files.size} 项") {
                    Column(Modifier.selectableGroup()) {
                        state.files.forEachIndexed { index, file ->
                            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant)
                            Row(Modifier.fillMaxWidth().selectable(selected = file.index == state.selected,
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
                                    Text("${file.size / 1024 / 1024} MB", style = MaterialTheme.typography.bodySmall,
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
        PushSection(if (state.busy) "正在处理" else "播放操作") {
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.progress.isNotBlank()) Text(state.progress, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (error.isNotBlank()) Surface(color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer, shape = MaterialTheme.shapes.medium) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("未能继续", style = MaterialTheme.typography.titleSmall)
                Text(error, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text("请检查输入或切换播放方式后重试。", style = MaterialTheme.typography.bodySmall)
            }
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
                else -> "播放"
            }, modifier = Modifier.fillMaxWidth())
        }
        if (state.busy) OutlinedButton(onClick = vm::cancel,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(16.dp)) {
            Text("取消解析或下载", modifier = Modifier.fillMaxWidth())
        }
        if (state.input.isBlank() && !state.busy && error.isBlank()) {
            Text("还没有播放内容，请粘贴地址或选择本地文件。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        }
    }
}

/** Keep mode, source, service and execution controls in readable functional groups. */
@Composable
private fun PushSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(pageAppearanceColor(true, MaterialTheme.colorScheme.surface), RoundedCornerShape(8.dp))
        .padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .28f))
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        content()
    }
}
