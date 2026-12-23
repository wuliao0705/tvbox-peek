package dev.yingzhou.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.*
import dev.yingzhou.app.subscription.AdapterKind

@Composable
internal fun CustomSourceEditor(record: LocalSource?, vm: CustomSourcesViewModel, dismiss: () -> Unit,
    initialKind: LocalSourceKind? = null) {
    var kind by remember(record?.id, initialKind) { mutableStateOf(record?.kind ?: initialKind ?: LocalSourceKind.PYTHON) }
    var name by remember(record?.id) { mutableStateOf(record?.name.orEmpty()) }
    var key by remember(record?.id) { mutableStateOf(record?.sourceKey.orEmpty()) }
    var url by remember(record?.id) { mutableStateOf(record?.url.orEmpty()) }
    var ext by remember(record?.id) { mutableStateOf(record?.extString.orEmpty()) }
    var headers by remember(record?.id) { mutableStateOf(record?.headerJSON ?: "{}") }
    var httpType by remember(record?.id) { mutableIntStateOf(if (record?.httpKind == AdapterKind.T4) 2 else if (record != null) 1 else 0) }
    var uri by remember(record?.id) { mutableStateOf<Uri?>(null) }
    var fileName by remember(record?.id) { mutableStateOf("") }
    var localError by remember { mutableStateOf("") }
    val busy by vm.busy.collectAsState()
    val error by vm.error.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen ->
        if (chosen != null) {
            val chosenName = vm.store.displayName(chosen).ifBlank { chosen.lastPathSegment.orEmpty() }
            val chosenKind = when (chosenName.substringAfterLast('.', "").lowercase()) {
                "py" -> LocalSourceKind.PYTHON
                "js" -> LocalSourceKind.JS
                else -> null
            }
            if (chosenKind == null) localError = "请选择 .py 或 .js 文件"
            else if (record != null && chosenKind != record.kind) localError = "替换文件须与原脚本类型相同；不同类型请新建"
            else {
                uri = chosen; fileName = chosenName; kind = chosenKind; localError = ""
                if (name.isBlank()) name = chosenName.substringBeforeLast('.')
            }
        }
    }
    val isHttp = kind == LocalSourceKind.HTTP
    val busyEscape = dev.yingzhou.app.ui.rememberBusyEscape(busy)
    dev.yingzhou.app.ui.YzConfirmDialog(
        title = when {
            record != null -> "编辑站源"
            initialKind == LocalSourceKind.HTTP -> "新增单 HTTP 站源"
            initialKind != null -> "导入手机 py/js 文件"
            else -> "导入自定义站源"
        },
        body = "",
        confirmLabel = if (busy) "正在校验…" else if (record == null) "导入" else "保存",
        confirmEnabled = !busy && name.isNotBlank() && (isHttp || uri != null || record != null),
        cancelEnabled = !busy || busyEscape,
        dismissible = !busy || busyEscape,
        onConfirm = {
            localError = ""
            val adapter = if (httpType == 2 || (httpType == 0 &&
                (url.contains("t4", true) || url.contains("type=4", true)))) AdapterKind.T4 else AdapterKind.CMS_JSON
            vm.save(record?.id, LocalSourceDraft(name, kind, url, key, ext, headers, adapter), uri, dismiss)
        },
        onDismiss = { if (!busy || busyEscape) dismiss() },
        extraContent = {
            Column(Modifier.fillMaxWidth().heightIn(max = 510.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (record == null && initialKind == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dev.yingzhou.app.ui.YzChip("本地 py/js", selected = !isHttp, onClick = { kind = LocalSourceKind.PYTHON; uri = null }, enabled = !busy)
                    dev.yingzhou.app.ui.YzChip("单 HTTP 站源", selected = isHttp, onClick = { kind = LocalSourceKind.HTTP; uri = null }, enabled = !busy)
                }
                if (!isHttp) {
                    dev.yingzhou.app.ui.YzTonalButton(
                        if (record != null) "选择替换脚本（可选）" else "选择手机 py/js 文件",
                        onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth())
                    Text(if (fileName.isBlank() && record == null) "未选择文件" else "已选择脚本文件", style = MaterialTheme.typography.bodySmall)
                    if (kind == LocalSourceKind.JS) Text("仅保存脚本与元信息，当前未启用 JS runtime。", color = MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(name, { name = it }, label = { Text("源名") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(key, { key = it }, label = { Text(if (record == null) "key（留空自动生成）" else "稳定 key") },
                    singleLine = true, enabled = !busy && record == null, modifier = Modifier.fillMaxWidth())
                if (isHttp) {
                    OutlinedTextField(url, { url = it }, label = { Text("完整 HTTP API 地址") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), enabled = !busy, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("自动", "JSON CMS", "T4").forEachIndexed { index, title ->
                            dev.yingzhou.app.ui.YzChip(title, selected = httpType == index, onClick = { httpType = index }, enabled = !busy)
                        }
                    }
                    if (httpType == 0) Text("自动：地址带 t4 或 type=4 使用 T4，其余 JSON CMS；可手动指定。", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(ext, { ext = it }, label = { Text("ext / 扩展参数（文本或 JSON）") }, minLines = 2, maxLines = 6, enabled = !busy, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(headers, { headers = it }, label = { Text("header JSON 对象") }, minLines = 2, maxLines = 6, enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                if (record == null) Text("重名会新增独立记录，不会覆盖已有脚本。", style = MaterialTheme.typography.bodySmall)
                else Text("改名保留原身份和文件；替换脚本校验成功后才提交，旧版本供后台和历史使用。", style = MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (busyEscape) dev.yingzhou.app.ui.BusyEscapeHint()
                if (localError.isNotBlank() || error.isNotBlank()) Text(localError.ifBlank { error }, color = MaterialTheme.colorScheme.error)
            }
        })
}
