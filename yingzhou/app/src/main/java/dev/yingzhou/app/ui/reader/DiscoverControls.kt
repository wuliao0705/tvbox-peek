package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.legado.DiscoverItem

/** Preserve source order, explicit line breaks and relative widths in the full menu. */
internal fun discoverMenuRows(items: List<DiscoverItem>): List<List<DiscoverItem>> {
    val rows = ArrayList<List<DiscoverItem>>()
    var row = ArrayList<DiscoverItem>()
    var occupied = 0
    fun emit() { if (row.isNotEmpty()) { rows += row.toList(); row = ArrayList(); occupied = 0 } }
    items.forEach { item ->
        if (item.label.isBlank() && !item.interactive) return@forEach
        val span = discoverMenuSpan(item)
        if (item.heading || item.wrapBefore || occupied + span > 12) emit()
        row += item; occupied += span
        if (item.heading || occupied >= 12) emit()
    }
    emit()
    return rows
}

internal fun discoverMenuSpan(item: DiscoverItem): Int = when {
    item.heading -> 12
    item.type in setOf("text", "password") -> kotlin.math.round(item.width * 12).toInt().coerceIn(8, 12)
    else -> kotlin.math.round(item.width * 12).toInt().coerceIn(2, 12)
}

@Composable
internal fun DiscoverControl(item: DiscoverItem, value: String?, enabled: Boolean, action: (String?) -> Unit) {
    var open by remember(item.id, item.title, item.choices) { mutableStateOf(false) }
    val current = value ?: item.initial
    when (item.type) {
        "select" -> {
            Surface(onClick = { open = true }, enabled = enabled && item.choices.isNotEmpty(),
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = .55f),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(item.label, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(current, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Icon(dev.yingzhou.app.ui.appGlyph("expand"), "选择${item.label}", Modifier.size(19.dp),
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
            if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(item.label) }, text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 450.dp)) {
                    items(item.choices.distinct(), key = { it }) { option ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { open = false; action(option) },
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(option, Modifier.weight(1f).padding(vertical = 8.dp), color = if (option == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                            if (option == current) Icon(dev.yingzhou.app.ui.appGlyph("check-circle"), "已选择", Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }, confirmButton = { TextButton({ open = false }) { Text("关闭") } })
        }
        "toggle" -> {
            TextButton(enabled = enabled, onClick = {
                val index = item.choices.indexOf(current)
                action(if (item.choices.isEmpty()) (current != "true").toString() else item.choices[(index + 1).mod(item.choices.size)])
            }) { Text("${item.label}：$current", style = MaterialTheme.typography.bodyMedium) }
        }
        "text", "password" -> {
            var text by remember(item.title, item.id, current) { mutableStateOf(current) }
            OutlinedTextField(text, { text = it.take(500) }, label = { Text(item.label) },
                trailingIcon = { IconButton({ action(text) }, enabled = enabled) { Icon(dev.yingzhou.app.ui.appGlyph("check"), "应用${item.title}") } },
                visualTransformation = if (item.type == "password") PasswordVisualTransformation() else VisualTransformation.None,
                singleLine = true, modifier = Modifier.widthIn(min = 160.dp, max = 280.dp), enabled = enabled)
        }
        else -> Surface(onClick = { action(null) }, enabled = enabled, shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .6f),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(item.label, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverMenuSheet(items: List<DiscoverItem>, values: Map<String, String>, enabled: Boolean,
    dismiss: () -> Unit, select: (DiscoverItem, String?) -> Unit, refresh: () -> Unit, active: String) {
    var keyword by remember { mutableStateOf("") }
    val rows = remember(items, keyword) {
        discoverMenuRows(if (keyword.isBlank()) items else items.filter { it.interactive && it.label.contains(keyword.trim(), true) })
    }
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.88f).navigationBarsPadding().padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("发现分类与筛选", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                IconButton(onClick = refresh, enabled = enabled) { Icon(dev.yingzhou.app.ui.appGlyph("refresh"), "刷新发现菜单") }
                IconButton(dismiss) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭发现菜单") }
            }
            if (items.size > 20) dev.yingzhou.app.ui.medialist.MediaQuery(keyword,
                { keyword = it.take(80) }, "查找分类或选项", Modifier.padding(vertical = 8.dp))
            if (rows.isEmpty()) Text("没有符合的分类", Modifier.padding(vertical = 16.dp), color = c.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f).imePadding(), verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(bottom = 20.dp)) {
                items(rows, key = { it.first().id }) { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        row.forEach { item -> key(item.id) {
                            Box(Modifier.weight(discoverMenuSpan(item).toFloat())) {
                                when {
                                    item.heading -> Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.width(4.dp).height(18.dp)
                                            .background(c.primary, RoundedCornerShape(2.dp)))
                                        Text(filterCaption(item.label),
                                            Modifier.padding(start = 8.dp),
                                            style = MaterialTheme.typography.titleMedium, color = c.onSurface)
                                    }
                                    !item.interactive -> Text(item.label, Modifier.padding(4.dp),
                                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                    item.type in setOf("select", "toggle", "text", "password") ->
                                        DiscoverControl(item, values[item.title], enabled) { value -> select(item, value) }
                                    else -> Surface(onClick = { select(item, null) }, enabled = enabled,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        color = if (item.id == active) c.primaryContainer else c.surfaceVariant.copy(.54f),
                                        contentColor = if (item.id == active) c.onPrimaryContainer else c.onSurface,
                                        shape = RoundedCornerShape(10.dp)) {
                                        Box(Modifier.padding(6.dp), contentAlignment = Alignment.Center) {
                                            Text(item.label, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                                style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        } }
                    }
                }
            }
        }
    }
}
