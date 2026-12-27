package dev.yingzhou.app.ui.reader
import androidx.compose.foundation.shape.RoundedCornerShape

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.legado.ImportRecord
import dev.yingzhou.app.ui.player.SearchSource

@Composable
private fun RuleDescription(row: ImportRecord) {
    val description = remember(row) {
        val host = runCatching { java.net.URI(row.url).host }.getOrNull()?.take(120).orEmpty()
        listOf(row.type, row.compatibility, host).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    if (row.comment.isNotBlank()) Text(row.comment, style = MaterialTheme.typography.bodySmall)
    Text("仅修改本地名称和分组。原始规则随书源保存，可从管理菜单导出。",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ReadingSourceView(row: ImportRecord, oldName: String?, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text("书源信息") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ReaderSectionHeader(row.source.name, "分组 · ${row.group.ifBlank { "未分组" }}")
            if (oldName != null) Text("与「$oldName」同址，勾选后会更新本地规则。", color = MaterialTheme.colorScheme.primary)
            RuleDescription(row)
        }
    }, confirmButton = { TextButton(onClick = dismiss) { Text("返回导入") } })
}

@Composable
internal fun ReadingSourceEditor(source: SearchSource, record: ImportRecord?, dismiss: () -> Unit,
    save: (String, String) -> Unit) {
    var name by remember(source) { mutableStateOf(source.name) }
    var group by remember(source) { mutableStateOf(record?.group.orEmpty()) }
    val max = if (record == null) 120 else 256
    val valid = name.trim().length in 1..max && name.none { it.isISOControl() } && group.length <= 512
    ReadingPaperDialog(if (record == null) "编辑名称" else "编辑书源", dismiss, "保存", valid, { save(name.trim(), group.trim()) }) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it.take(max) }, Modifier.fillMaxWidth(), label = { Text("书源名称") },
                singleLine = true, isError = !valid, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            if (record != null) {
                OutlinedTextField(group, { group = it.take(512) }, Modifier.fillMaxWidth(), label = { Text("分组") }, singleLine = true, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                RuleDescription(record)
            } else Text("只修改显示名称，保留本地 Python 文件和阅读进度。", style = MaterialTheme.typography.bodySmall)
        }
    }
}
