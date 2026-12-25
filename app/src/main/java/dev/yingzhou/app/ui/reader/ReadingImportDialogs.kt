package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.yingzhou.app.reader.legado.IMPORT_BYTES
import dev.yingzhou.app.reader.legado.IMPORT_LIMIT
import dev.yingzhou.app.reader.legado.ImportRecord

@Composable
internal fun ReadingPaperDialog(title: String, dismiss: () -> Unit, confirm: String, enabled: Boolean,
    onConfirm: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Dialog(dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 520.dp).fillMaxWidth().imePadding().heightIn(max = 720.dp),
            shape = RoundedCornerShape(12.dp), color = colors.surface) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(title, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                content()
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = dismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("取消") }
                    Spacer(Modifier.width(10.dp))
                    Button(enabled = enabled, onClick = onConfirm,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(confirm) }
                }
            }
        }
    }
}

@Composable
internal fun ReadingImportInput(kind: ReadingImportKind, history: List<String>, remove: (String) -> Unit,
    dismiss: () -> Unit, submit: (String) -> Unit) {
    val url = kind == ReadingImportKind.Url
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    fun change(value: String) {
        error = when {
            url && value.length > 4096 -> "网址过长，粘贴 JSON 请用「粘贴文本」"
            value.length > IMPORT_BYTES -> IMPORT_LIMIT
            else -> ""
        }
        // 超限只报错并禁用确认，不清空已粘贴内容（旧版一超限整段消失，
        // 用户连删减修正的机会都没有，只能重粘）。
        text = value
    }
    ReadingPaperDialog(kind.label, dismiss, "预览书源", text.isNotBlank() && error.isBlank(), { submit(text) }) {
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                // Avoid binding hundreds of thousands of characters to the IME, layout or saved state.
                if (!url && text.length > 8192) {
                    Text("已粘贴 ${text.length} 字符 · 预览时将读取全文", color = MaterialTheme.colorScheme.primary)
                    Text(text.take(240), style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                } else OutlinedTextField(text, ::change, Modifier.fillMaxWidth(),
                    label = { Text(if (url) "书源网址 URL" else "书源 JSON") },
                    placeholder = { Text(if (url) "https://…" else "粘贴单个书源或书源数组") },
                    keyboardOptions = KeyboardOptions(keyboardType = if (url) KeyboardType.Uri else KeyboardType.Text),
                    minLines = if (url) 1 else 3, maxLines = if (url) 3 else 6, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
                if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Row {
                    TextButton(onClick = {
                        val clip = runCatching { (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull()
                        if (clip.isNullOrBlank()) error = "剪贴板没有文字，请复制后重试或用本地导入"
                        else change(clip)
                    }) { Text("从剪贴板粘贴") }
                    if (text.isNotEmpty() || error.isNotEmpty()) TextButton(onClick = { change("") }) { Text("清空") }
                }
                Text(if (url) "只下载 JSON，导入后会保留网址历史。" else "支持 JSON 对象或数组，最大 8 MiB。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (url) items(history, key = { it }) { link ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (text == link) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .45f))
                    .clickable { change(link) }.heightIn(min = 56.dp).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (text == link) Text("✓", Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary)
                    Text(link.substringBefore('?'), Modifier.weight(1f).padding(horizontal = 10.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        color = if (text == link) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurface)
                    TextButton(onClick = { remove(link) },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("删除", color = if (text == link) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReadingImportSelection(data: ReadingImportPreview, dismiss: () -> Unit,
    confirm: (Set<String>, String, Boolean) -> Unit) {
    val batch = data.batch
    val ids = remember(data) { batch.rows.map { it.source.id }.toSet() }
    // 已有同址源：规则有变化的默认勾选更新（旧版默认不勾，重导入等于没更新，
    // 用户体感「更新了还是老样子」）；无变化的默认不勾，避免无谓覆盖本地编辑。
    val changedIds = remember(data) { batch.rows.filter { row ->
        val old = data.existing[row.source.id]
        old != null && old.snapshot.extend.substringBefore('|') !=
            row.source.snapshot.extend.substringBefore('|')
    }.map { it.source.id }.toSet() }
    var selected by remember(data) { mutableStateOf(ids - data.existing.keys + changedIds) }
    var keep by remember { mutableStateOf(true) }
    var group by remember { mutableStateOf("") }
    var groupOpen by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<ImportRecord?>(null) }
    val colors = MaterialTheme.colorScheme
    val hasUpdates = remember(data) { ids.any { it in data.existing } }
    ReadingPaperDialog("导入书源", dismiss, "确认导入", selected.isNotEmpty(), { confirm(selected, group, keep) }) {
        LazyColumn(Modifier.weight(1f, fill = false)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { groupOpen = !groupOpen },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("自定义分组") }
                    if (hasUpdates) Row(Modifier.heightIn(min = 48.dp).clickable { keep = !keep }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(keep, { keep = it })
                        Text("保留原名", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (groupOpen || group.isNotEmpty()) OutlinedTextField(group, { group = it.take(100) }, Modifier.fillMaxWidth(),
                    label = { Text("分组（留空随导入源）") }, singleLine = true, shape = RoundedCornerShape(12.dp), colors = yzOutlinedTextFieldColors())
                val note = buildList {
                    if (hasUpdates) add("标「有更新」的已有项已默认勾选，确认后更新规则；「无变化」默认不勾。保留原名指沿用本地名称。")
                    if (batch.duplicates > 0) add("${batch.duplicates} 项同址重复，以最后一项为准。")
                    if (batch.unsupported > 0) add("已跳过 ${batch.unsupported} 个非文字及漫画书源。")
                    add("仅解析基础规则，不运行书源中的 JS。")
                }
                Text(note.joinToString("\n"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                TextButton(onClick = { selected = if (selected == ids) emptySet() else ids },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("${if (selected == ids) "取消全选" else "全选"}（${selected.size}/${ids.size}）")
                }
            }
            if (batch.rows.isEmpty()) item {
                ReaderEmptyState("没有可导入的书源", "解析结果为空，换一份 JSON 或网址再预览。")
            }
            items(batch.rows, key = { it.source.id }) { row ->
                val id = row.source.id
                val checked = id in selected
                val toggle = { selected = if (checked) selected - id else selected + id }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (checked) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .45f))
                    .clickable { toggle() }.heightIn(min = 64.dp)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (checked) "✓" else "○",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = if (checked) colors.onPrimary else colors.onSurfaceVariant)
                    Checkbox(checked, { toggle() },
                        colors = CheckboxDefaults.colors(
                            checkedColor = if (checked) colors.onPrimary else colors.primary,
                            checkmarkColor = colors.primary,
                            uncheckedColor = colors.onSurfaceVariant))
                    Column(Modifier.weight(1f)) {
                        Text(row.source.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            color = if (checked) colors.onPrimary else colors.onSurface)
                        Text("${row.type} · ${group.ifBlank { row.source.groupName }}", maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = if (checked) colors.onPrimary.copy(alpha = .85f) else colors.onSurfaceVariant)
                        Text(row.compatibility, style = MaterialTheme.typography.labelSmall,
                            color = if (checked) colors.onPrimary else colors.primary)
                    }
                    if (id in changedIds) Text("有更新", style = MaterialTheme.typography.labelSmall,
                        color = if (checked) colors.onPrimary else colors.primary)
                    else if (id in data.existing) Text("已有·无变化", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    TextButton(onClick = { view = row }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("查看", color = if (checked) colors.onPrimary else colors.primary) }
                }
            }
        }
    }
    view?.let { row -> ReadingSourceView(row, data.existing[row.source.id]?.name) { view = null } }
}
