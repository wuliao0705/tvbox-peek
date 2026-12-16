package dev.yingzhou.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.diagnostics.AppLog
import dev.yingzhou.app.diagnostics.LogEntry
import dev.yingzhou.app.ui.SvgIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(onBack: () -> Unit) {
    val rows by AppLog.entries.collectAsState()
    val enabled by AppLog.enabled.collectAsState()
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("全部") }
    var onlyErrors by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val report = rows.lastOrNull { it.category == "上次退出" }
    val selected = remember(rows, query, kind, onlyErrors) { rows.asReversed().filter {
        (kind == "全部" || it.category == kind) && (!onlyErrors || it.level == "ERROR") &&
            (query.isBlank() || listOf(it.title, it.detail, it.address, it.category).any { text -> text.contains(query, true) })
    } }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch {
            message = runCatching { withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { it.write(AppLog.export(selected).toByteArray()) }
                    ?: error("文件未打开")
            }; "日志已导出" }.getOrElse { "导出失败：${it.javaClass.simpleName}" }
        }
    }
    BackHandler(onBack = onBack)
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("清空日志？") },
        text = { Text("将移除本机已记录的诊断条目。") },
        confirmButton = { TextButton(onClick = {
            message = runCatching { AppLog.clear(); "日志已清空" }.getOrElse { "部分日志清理失败，请重试" }
            confirmClear = false
        }) { Text("清空") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("取消") } })
    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent, topBar = { TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        title = { Text("日志查看") }, navigationIcon = {
        IconButton(onClick = onBack) { SvgIcon("arrow", "返回设置") }
    }, actions = {
        IconButton(onClick = { export.launch("yingzhou-log-${System.currentTimeMillis()}.txt") }) { SvgIcon("folder", "导出日志") }
        TextButton(onClick = { confirmClear = true }, enabled = rows.isNotEmpty()) {
            SvgIcon("delete", "删除全部日志", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(4.dp)); Text("清空全部", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelMedium)
        }
    }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("日志记录", style = MaterialTheme.typography.titleSmall)
                    Text("${selected.size} / ${rows.size} 条 · ${rows.count { it.method.isNotBlank() }} 请求 · ${rows.count { it.level == "ERROR" }} 错误",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(enabled, AppLog::setEnabled)
            }
            if (report != null && kind != "上次退出") Surface(onClick = {
                kind = "上次退出"; onlyErrors = false; query = ""
            }, color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(report.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (report.level == "ERROR") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface)
                    Text("查看详情", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 8.dp), singleLine = true,
                placeholder = { Text("筛选关键词 / 来源 / 错误码") }, leadingIcon = { SvgIcon("search", null) })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(onlyErrors, { onlyErrors = !onlyErrors }, label = { Text("仅错误") })
                (listOf("全部", "上次退出", "换集", "播放", "弹幕") + rows.map { it.category }).distinct().forEach { category ->
                    FilterChip(kind == category, { kind = category; if (category == "上次退出" || category == "换集") { onlyErrors = false; query = "" } }, label = { Text(category) })
                }
            }
            if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.labelSmall)
            if (selected.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (enabled) "暂无匹配日志，操作后将自动记录。" else "日志记录已关闭。")
            } else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(selected, key = { it.id }) { entry -> LogCard(entry) {
                    clipboard.setText(AnnotatedString(AppLog.export(listOf(entry))))
                    message = "已复制该条日志"
                } }
            }
        }
    }
}

@Composable
private fun LogCard(e: LogEntry, copy: () -> Unit) {
    val clock = remember(e.time) { SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date(e.time)) }
    Surface(shape = MaterialTheme.shapes.medium, color = if (e.level == "ERROR")
        MaterialTheme.colorScheme.errorContainer.copy(alpha = .36f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${e.level} · ${e.category}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = if (e.level == "ERROR") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                Text(clock, style = MaterialTheme.typography.labelSmall)
                IconButton(onClick = copy, modifier = Modifier.size(48.dp)) { SvgIcon("copy", "复制日志") }
            }
            Text(e.title, style = MaterialTheme.typography.bodyMedium)
            if (e.address.isNotBlank()) Text("${e.method} ${e.address}", style = MaterialTheme.typography.labelSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (e.status != 0 || e.elapsedMs > 0) Text(listOfNotNull(e.status.takeIf { it != 0 }?.let { "HTTP $it" },
                e.elapsedMs.takeIf { it > 0 }?.let { "$it ms" }).joinToString(" · "), style = MaterialTheme.typography.labelSmall)
            if (e.detail.isNotBlank()) Text(e.detail, style = MaterialTheme.typography.bodySmall,
                maxLines = if (e.category == "上次退出") Int.MAX_VALUE else 8, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
