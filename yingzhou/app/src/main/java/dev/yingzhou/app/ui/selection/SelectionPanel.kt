package dev.yingzhou.app.ui.selection

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import dev.yingzhou.app.ui.medialist.mediaReadingColor
import dev.yingzhou.app.ui.medialist.MediaQuery
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.PlayGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Bounded, inline directory. Host owns overlays and video bounds. No data resolution occurs here. */
@Composable
fun SelectionPanel(
    groups: List<PlayGroup>, selectedGroup: Int, selectedEpisode: Int,
    onSelect: (Int, Int) -> Unit, modifier: Modifier = Modifier,
    title: String = "选集", unit: String = "集", preferList: Boolean = false,
    onClose: (() -> Unit)? = null, focusSearch: Boolean = false, stateKey: String = "",
    declaredCount: Int? = null,
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val displayUnit = SelectionPresentation.displayUnit(unit, title)
    var toolsExpanded by rememberSaveable(stateKey) { mutableStateOf(true) }
    val keyboard = LocalFocusManager.current
    var browseGroup by rememberSaveable(stateKey) { mutableIntStateOf(selectedGroup) }
    var reversed by rememberSaveable(stateKey) { mutableStateOf(false) }
    var listMode by rememberSaveable(stateKey) { mutableStateOf(preferList) }
    var query by rememberSaveable(stateKey) { mutableStateOf("") }
    var searchOpen by rememberSaveable(stateKey) { mutableStateOf(focusSearch) }
    var manualSize by rememberSaveable(stateKey) { mutableIntStateOf(0) }
    var page by rememberSaveable(stateKey) { mutableIntStateOf(0) }
    var locate by remember { mutableIntStateOf(0) }
    var anchor by remember { mutableStateOf<SelectionAddress?>(null) }
    var jumpOpen by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val safeGroup = browseGroup.coerceIn(0, groups.lastIndex.coerceAtLeast(0))
    val count = groups.getOrNull(safeGroup)?.episodes?.size ?: 0
    val term = query.trim()
    val searching = term.isNotEmpty()
    // key resets stale results immediately, including when replacing the underlying source list.
    val hits by key(System.identityHashCode(groups), term) {
        produceState<List<SelectionAddress>?>(null) {
            if (searching) {
                delay(140)
                value = withContext(Dispatchers.Default) { SelectionRules.search(groups, term) { ensureActive() } }
            }
        }
    }
    val directory = remember(safeGroup, count, searching, hits) {
        SelectionDirectory(safeGroup, count, if (searching) hits.orEmpty() else null)
    }
    val list = rememberLazyListState()
    val grid = rememberLazyGridState()
    val rangeList = rememberLazyListState()
    LaunchedEffect(stateKey, selectedGroup, selectedEpisode) {
        browseGroup = selectedGroup
        anchor = SelectionAddress(selectedGroup, selectedEpisode)
        locate++
    }
    LaunchedEffect(searchOpen) { if (searchOpen) searchFocus.requestFocus() }
    BackHandler(searchOpen) { keyboard.clearFocus(); query = ""; searchOpen = false }
    BoxWithConstraints(modifier.background(mediaReadingColor())) {
        val fontScale = density.fontScale
        val compact = SelectionPresentation.compactHeight(maxHeight.value, fontScale)
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        LaunchedEffect(compact, imeVisible) { if (compact || imeVisible) toolsExpanded = false }
        val headerLimit = SelectionPresentation.toolsBudget(maxHeight.value).dp
        val titleList = SelectionPresentation.preferTitleList(listMode,
            groups.getOrNull(safeGroup)?.episodes.orEmpty().map { it.name }, maxWidth.value, fontScale)
        val size = if (manualSize in listOf(50, 100, 200)) manualSize else SelectionRules.pageSize(maxWidth.value, fontScale, titleList)
        val pages = SelectionRules.pageCount(directory.size, size)
        val safePage = page.coerceIn(0, (pages - 1).coerceAtLeast(0))
        val window = SelectionRules.range(directory.size, safePage, size)
        LaunchedEffect(directory, reversed, size, locate) {
            val target = anchor ?: SelectionAddress(selectedGroup, selectedEpisode)
            val position = directory.positionOf(target, reversed)
            page = SelectionRules.pageOf(position.coerceAtLeast(0), directory.size, size)
        }
        LaunchedEffect(directory, safePage, reversed, titleList, locate, size) {
            val position = directory.positionOf(anchor ?: SelectionAddress(selectedGroup, selectedEpisode), reversed)
            val within = if (position in window) position - window.first else 0
            if (!window.isEmpty()) {
                if (titleList) list.scrollToItem(within) else grid.scrollToItem(within)
            }
            if (pages > 1) rangeList.scrollToItem(safePage)
        }
        Column(Modifier.fillMaxSize()) {
            // Persistent compact header leaves directory viewport available in landscape.
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("search"), "搜索全部线路或卷册", { searchOpen = !searchOpen; if (!searchOpen) query = "" })
                SelectionIcon(if (toolsExpanded) dev.yingzhou.app.ui.appGlyph("collapse") else dev.yingzhou.app.ui.appGlyph("settings"),
                    if (toolsExpanded) "收起目录工具" else "展开线路、排序与分段工具", { toolsExpanded = !toolsExpanded })
                if (onClose != null) SelectionIcon(dev.yingzhou.app.ui.appGlyph("close"), "收起$title", onClose)
            }
            if (searchOpen) MediaQuery(query, { query = it.take(120) }, "搜索名称、卷册或原始序号",
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).focusRequester(searchFocus))
            if (toolsExpanded) Column(Modifier.fillMaxWidth().heightIn(max = headerLimit).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SelectionSourceRow(groups, safeGroup, onSelect = {
                    keyboard.clearFocus(); browseGroup = it; query = ""; page = 0; anchor = SelectionAddress(it, 0)
                }, modifier = Modifier.weight(1f), unit = displayUnit, heading = "线路 / 卷册")
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SelectionIcon(if (reversed) dev.yingzhou.app.ui.appGlyph("down") else dev.yingzhou.app.ui.appGlyph("up"),
                    if (reversed) "倒序，点击切换正序" else "正序，点击切换倒序", { reversed = !reversed })
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("locate"), "定位当前$displayUnit", {
                    keyboard.clearFocus(); query = ""; browseGroup = selectedGroup
                    anchor = SelectionAddress(selectedGroup, selectedEpisode); locate++
                }, enabled = groups.getOrNull(selectedGroup)?.episodes?.getOrNull(selectedEpisode) != null)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("number"), "输入原始序号跳转", { jumpOpen = true }, enabled = count > 0)
                SelectionIcon(if (listMode) dev.yingzhou.app.ui.appGlyph("grid") else dev.yingzhou.app.ui.appGlyph("list"),
                    if (listMode) "切换网格" else "切换完整标题列表", { listMode = !listMode })
                Text(if (reversed) "倒序" else "正序", Modifier.padding(horizontal = 8.dp),
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (pages > 1) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(Modifier.weight(1f), state = rangeList, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(pages, key = { it }) { index ->
                            val part = SelectionRules.range(directory.size, index, size)
                            val first = directory.addressAt(part.first, reversed)
                            val last = directory.addressAt(part.last, reversed)
                            val label = if (searching) "结果 ${part.first + 1}–${part.last + 1}"
                                else "${first.episode + 1}–${last.episode + 1}"
                            FilterChip(selected = index == safePage, onClick = { page = index; keyboard.clearFocus() },
                                modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(8.dp), border = null, label = { Text(label) })
                        }
                    }
                    var sizeMenu by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { sizeMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("$size / 段") }
                        DropdownMenu(expanded = sizeMenu, onDismissRequest = { sizeMenu = false }) {
                            DropdownMenuItem(text = { Text("自动密度") }, onClick = { manualSize = 0; sizeMenu = false })
                            listOf(50, 100, 200).forEach { value ->
                                DropdownMenuItem(text = { Text("每段 $value 项") }, onClick = { manualSize = value; sizeMenu = false })
                            }
                        }
                    }
                }
            }
            val loaded = groups.sumOf { it.episodes.size }
            if (declaredCount != null && declaredCount != loaded) Text(
                "源标注 $declaredCount $displayUnit · 已载入 $loaded 项，以实际目录为准",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant)
            if (searching) Text(if (hits == null) "正在搜索全部目录…" else "全目录匹配 ${directory.size} 项 · 保留原序号",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            if (!toolsExpanded) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${if (reversed) "倒序" else "正序"} · ${directory.size} $displayUnit",
                    Modifier.weight(1f).padding(start = 16.dp), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("left"), "上一段", { page = (safePage - 1).coerceAtLeast(0) }, enabled = safePage > 0)
                Text("${if (pages == 0) 0 else safePage + 1}/$pages", style = MaterialTheme.typography.labelMedium)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("chevron"), "下一段", { page = (safePage + 1).coerceAtMost((pages - 1).coerceAtLeast(0)) }, enabled = safePage + 1 < pages)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("locate"), "定位当前$displayUnit", {
                    keyboard.clearFocus(); query = ""; browseGroup = selectedGroup
                    anchor = SelectionAddress(selectedGroup, selectedEpisode); locate++
                }, enabled = groups.getOrNull(selectedGroup)?.episodes?.getOrNull(selectedEpisode) != null)
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .35f))
            if (directory.size == 0) Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(when { searching && hits == null -> "正在查找…"; searching -> "没有匹配项，试试名称或原始序号"; else -> "当前线路或卷册暂无目录" },
                    Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            } else if (titleList) LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list,
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(window.count(), key = { offset -> directory.addressAt(window.first + offset, reversed).let { "${it.group}:${it.episode}" } },
                    contentType = { "selection-list" }) { offset ->
                    val address = directory.addressAt(window.first + offset, reversed)
                    SelectionEntry(groups, address, selectedGroup, selectedEpisode, displayUnit, searching, true, onSelect)
                }
            } else LazyVerticalGrid(columns = GridCells.Adaptive((88f * fontScale.coerceAtLeast(1f)).dp),
                modifier = Modifier.fillMaxWidth().weight(1f), state = grid,
                contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(window.count(), key = { offset -> directory.addressAt(window.first + offset, reversed).let { "${it.group}:${it.episode}" } },
                    contentType = { "selection-grid" }) { offset ->
                    val address = directory.addressAt(window.first + offset, reversed)
                    SelectionEntry(groups, address, selectedGroup, selectedEpisode, displayUnit, searching, false, onSelect)
                }
            }
        }
    }
    if (jumpOpen) SelectionJumpDialog(count, displayUnit, onDismiss = { jumpOpen = false }) { original ->
        keyboard.clearFocus(); query = ""; anchor = SelectionAddress(safeGroup, original)
        locate++; jumpOpen = false
    }
}

@Composable
private fun SelectionEntry(groups: List<PlayGroup>, address: SelectionAddress, selectedGroup: Int, selectedEpisode: Int,
    unit: String, searching: Boolean, list: Boolean, select: (Int, Int) -> Unit) {
    val group = groups.getOrNull(address.group) ?: return
    val episode = group.episodes.getOrNull(address.episode) ?: return
    val active = address.group == selectedGroup && address.episode == selectedEpisode
    val detail = buildString {
        append("${address.episode + 1} / ${group.episodes.size}")
        if (active) append(" · 当前")
        if (episode.url.isBlank()) append(" · 暂无地址")
        if (searching) append(" · ${group.name.ifBlank { "线路${address.group + 1}" }}")
    }
    SelectionCell(episode.name.ifBlank { "第 ${address.episode + 1} $unit" }, active,
        onClick = { select(address.group, address.episode) }, subtitle = detail, list = list,
        compactNumber = !list && !searching, unit = unit, enabled = episode.url.isNotBlank())
}

/** No fixed text height: two-line titles and larger accessibility fonts grow with the cell. */
@Composable
fun SelectionCell(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    subtitle: String? = null, list: Boolean = false, compactNumber: Boolean = false, unit: String = "集",
    enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val display = if (compactNumber) episodeDisplayLabel(name, unit) else name
    Surface(onClick = onClick, enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            this.selected = selected
            contentDescription = name + if (selected) "，当前选择" else if (!enabled) "，暂无地址" else ""
        }, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card),
        color = if (selected) colors.primaryContainer else colors.surfaceVariant.copy(alpha = .45f),
        contentColor = when {
            selected -> colors.onPrimaryContainer
            !enabled -> colors.outline
            else -> colors.onSurface
        }) {
        Column(Modifier.padding(horizontal = if (list) 16.dp else 8.dp, vertical = 12.dp),
            horizontalAlignment = if (list) Alignment.Start else Alignment.CenterHorizontally) {
            Text(display, style = if (list) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = if (list) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, Modifier.padding(top = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.onPrimaryContainer.copy(alpha = .8f) else colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun SelectionIcon(icon: ImageVector, label: String, click: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = click, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(icon, label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SelectionJumpDialog(total: Int, unit: String, onDismiss: () -> Unit, jump: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val number = input.toIntOrNull()
    val valid = number != null && number in 1..total
    dev.yingzhou.app.ui.player.PlayerSettingsDialog(onDismissRequest = onDismiss, title = { Text("定位到原始序号") }, text = {
        OutlinedTextField(input, { input = it.filter(Char::isDigit).take(9) }, singleLine = true,
            label = { Text("第几$unit（1–$total）") }, supportingText = { Text("按当前线路或卷册的原始目录序号定位") },
            isError = input.isNotEmpty() && !valid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (valid) jump(number!! - 1) }))
    }, confirmButton = { TextButton(onClick = { if (valid) jump(number!! - 1) }, enabled = valid) { Text("定位") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
