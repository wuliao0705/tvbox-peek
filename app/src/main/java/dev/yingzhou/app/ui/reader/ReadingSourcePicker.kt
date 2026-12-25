package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import dev.yingzhou.app.ui.YzShape

import dev.yingzhou.app.ui.YzBottomSheet

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.InlineEmptyState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReadingSourcePicker(sources: List<SearchSource>, selected: String?, dismiss: () -> Unit,
    manage: () -> Unit, choose: (SearchSource) -> Unit) {
    var query by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<SearchSource?>(null) }
    var group by remember { mutableStateOf("") }
    val groups = sources.map { it.groupName }.distinct()
    val shown = sources.filter { (group.isBlank() || it.groupName == group) &&
        (query.isBlank() || it.name.contains(query, true) || it.groupName.contains(query, true)) }
    YzBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.75f).navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("筛选发现源", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                TextButton(onClick = { dismiss(); manage() },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("管理") }
                IconButton(dismiss, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
                    Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭选源") }
            }
            OutlinedTextField(query, { query = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("搜索书源或分组") }, leadingIcon = { Icon(dev.yingzhou.app.ui.appGlyph("search"), null) }, colors = yzOutlinedTextFieldColors(), shape = RoundedCornerShape(12.dp))
            Text("轻按切换站点 · 长按完整预览该源发现页样式", Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (groups.size > 1) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton({ expanded = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(readerChoiceLabel(group.ifBlank { "全部分组" }, group.isNotBlank()))
                        Icon(dev.yingzhou.app.ui.appGlyph("expand"), null) }
                    DropdownMenu(expanded, { expanded = false }) {
                        DropdownMenuItem(text = { Text(readerChoiceLabel("全部分组", group.isBlank())) },
                            onClick = { group = ""; expanded = false })
                        groups.forEach { name -> DropdownMenuItem(
                            text = { Text(readerChoiceLabel(name, group == name)) },
                            onClick = { group = name; expanded = false }) }
                    }
                }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(shown, key = { it.id }) { source ->
                    val active = source.id == selected
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = .45f))
                        .combinedClickable(
                        onClickLabel = "切换到${source.name}",
                        onLongClickLabel = "完整预览${source.name}发现页",
                        onClick = { choose(source) },
                        onLongClick = { preview = source })
                        .heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(source.name, style = MaterialTheme.typography.bodyLarge,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                            Text(source.groupName.ifBlank { "未分组" }, style = MaterialTheme.typography.bodySmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary.copy(alpha = .85f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (active) "✓" else "○",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = if (active) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (shown.isEmpty()) item {
                    InlineEmptyState(
                        "没有匹配的书源", "换个关键词，或去书源管理导入/启用更多书源。",
                        icon = dev.yingzhou.app.ui.appGlyph("book"),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
        }
    }
    preview?.let { source ->
        ReadingSourcePreview(source, source.id == selected, dismiss = { preview = null },
            switch = { preview = null; choose(source) })
    }
}
