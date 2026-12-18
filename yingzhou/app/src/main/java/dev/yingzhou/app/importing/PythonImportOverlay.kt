package dev.yingzhou.app.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Rendered over MainActivity's real browsing page; dismissing never finishes an Activity. */
@Composable
internal fun PythonImportOverlay(model: PythonImportViewModel, onConfirm: () -> Unit) {
    // Observe revision before copying rows: session IO publishes changes through this state.
    @Suppress("UNUSED_VARIABLE") val revision = model.revision
    if (model.error.isNotBlank()) {
        AlertDialog(onDismissRequest = { model.clearError() }, title = { Text("导入提示") },
            text = { Text(model.error) }, confirmButton = { Button(onClick = { model.clearError() }) { Text("确定") } })
        return
    }
    if (model.sessions.isEmpty()) return
    val entries = model.sessions.flatMap { it.items }.map { it.copy() }
    val busy = model.busy
    val pending = entries.any { it.status == "STAGED" || it.status == "READING" }
    AlertDialog(
        onDismissRequest = { if (busy) model.cancel() else model.dismiss() },
        title = { Text("导入到映舟") },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("确认后将 .py 文件加入本地源；当前使用的源保持原选择。", style = MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // 同名 .py（如两个 a.py）同状态时 name|status 会撞 key 崩：带下标。
                    items(entries.withIndex().toList(), key = { it.index.toString() + "|" + it.value.name + "|" + it.value.status }) { (_, item) ->
                        Column(Modifier.fillMaxWidth()) {
                            Text(item.name, style = MaterialTheme.typography.bodyMedium)
                            Text(importStatusText(item), style = MaterialTheme.typography.bodySmall,
                                color = if (item.status == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (pending || busy) {
                Button(onClick = onConfirm, enabled = !busy && entries.any { it.status == "STAGED" }) { Text("开始导入") }
            } else {
                Button(onClick = { model.dismiss() }) { Text("完成") }
            }
        },
        dismissButton = {
            if (busy) OutlinedButton(onClick = { model.cancel() }) { Text("取消剩余项") }
            else if (pending) OutlinedButton(onClick = { model.dismiss() }) { Text("取消") }
        },
    )
}

private fun importStatusText(item: PythonImportSession.Item): String = when (item.status) {
    "READING" -> "正在读取…"
    "STAGED", "SUCCESS" -> item.detail
    "CANCELLED" -> "已取消"
    else -> "失败：${item.detail}"
}
