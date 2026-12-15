package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.ui.appearance.pageAppearanceColor

internal data class DiscoverSection(val title: String, val items: List<DiscoverItem>)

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

/** Filters are laid out as independent rows; they never compete with the scene picker. */
internal fun discoverControlRows(items: List<DiscoverItem>): List<List<DiscoverItem>> {
    val rows = ArrayList<List<DiscoverItem>>()
    var row = ArrayList<DiscoverItem>()
    var occupied = 0
    fun emit() {
        if (row.isNotEmpty()) { rows += row.toList(); row = ArrayList(); occupied = 0 }
    }
    items.forEach { item ->
        if (item.label.isBlank()) return@forEach
        val span = discoverMenuSpan(item)
        if (item.wrapBefore || occupied + span > 12) emit()
        row += item
        occupied += span
        if (occupied >= 12) emit()
    }
    emit()
    return rows
}

@Composable
internal fun DiscoverScenePicker(sections: List<DiscoverSection>, selected: Int,
    enabled: Boolean, onSelect: (Int) -> Unit) {
    if (sections.size <= 1) return
    val safe = selected.coerceIn(sections.indices)
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text("发现场景", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 5.dp, bottom = 2.dp)) {
                items(sections.size, key = { index -> "$index:${sections[index].title}" }) { index ->
                    val section = sections[index]
                    FilterChip(selected = index == safe, enabled = enabled,
                        onClick = { onSelect(index) }, label = {
                            Text(section.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        })
                }
            }
        }
    }
}

@Composable
internal fun DiscoverFilterRows(items: List<DiscoverItem>, values: Map<String, String>,
    enabled: Boolean, action: (DiscoverItem, String?) -> Unit) {
    val rows = remember(items) { discoverControlRows(items) }
    if (rows.isEmpty()) return
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp), tonalElevation = 1.dp) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("筛选", Modifier.padding(horizontal = 3.dp), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    row.forEach { item ->
                        Box(Modifier.weight(discoverMenuSpan(item).toFloat(), fill = true)) {
                            DiscoverControl(item, values[item.title], enabled) { value -> action(item, value) }
                        }
                    }
                }
            }
        }
    }
}
internal fun discoverSections(items: List<DiscoverItem>): List<DiscoverSection> {
    val result = ArrayList<DiscoverSection>()
    var title = "分类"
    var group = ArrayList<DiscoverItem>()
    fun emit() { if (group.isNotEmpty()) { result += DiscoverSection(title, group.toList()); group = ArrayList() } }
    items.forEach { item ->
        if (item.heading) { emit(); title = item.label }
        else if (item.url.isNotBlank()) group += item
    }
    emit()
    return result
}

@Composable
internal fun DiscoverControl(item: DiscoverItem, value: String?, enabled: Boolean, action: (String?) -> Unit) {
    var open by remember(item.id) { mutableStateOf(false) }
    val current = value ?: item.initial
    when (item.type) {
        "select" -> {
            TextButton(onClick = { open = true }, enabled = enabled, contentPadding = PaddingValues(horizontal = 6.dp)) {
                Text("${item.label}：$current", maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium)
                Icon(dev.yingzhou.app.ui.appGlyph("expand"), null, Modifier.size(17.dp))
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
        else -> OutlinedButton(onClick = { action(null) }, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp)) {
            Text(item.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                                    item.heading -> Text(item.label, Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 3.dp),
                                        style = MaterialTheme.typography.titleSmall, color = c.onSurface)
                                    !item.interactive -> Text(item.label, Modifier.padding(4.dp),
                                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                    item.type in setOf("select", "toggle", "text", "password") ->
                                        DiscoverControl(item, values[item.title], enabled) { value -> select(item, value) }
                                    else -> Surface(onClick = { select(item, null) }, enabled = enabled,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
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
