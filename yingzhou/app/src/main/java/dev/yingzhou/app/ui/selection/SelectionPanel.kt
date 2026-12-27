package dev.yingzhou.app.ui.selection

import dev.yingzhou.app.ui.yzOutlinedTextFieldColors

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import dev.yingzhou.app.ui.medialist.mediaReadingColor
import dev.yingzhou.app.ui.medialist.MediaQuery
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.ui.InlineEmptyState
import dev.yingzhou.app.ui.LocalThemeDark
import dev.yingzhou.app.ui.YzAlpha
import dev.yingzhou.app.ui.YzElevation
import dev.yingzhou.app.ui.YzGhostButton
import dev.yingzhou.app.ui.YzPrimaryButton
import dev.yingzhou.app.ui.YzShape
import dev.yingzhou.app.ui.YzSpace
import dev.yingzhou.app.ui.YzWakeMark
import dev.yingzhou.app.ui.yzEdgeBrush
import dev.yingzhou.app.ui.yzPressScale
import dev.yingzhou.app.ui.yzQuietBrush
import dev.yingzhou.app.ui.yzSelectedBrush
import dev.yingzhou.app.ui.yzSelectedEdgeBrush
import dev.yingzhou.app.ui.yzSheenBrush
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
    // 章节/话数目录两处同设计（2026-12-26 哥哥）：详情进正文前目录与正文内
    // 目录抽屉同一组件；一列/三列、正倒序、每段多少全局持久化，两处打开一致，
    // 不因入口不同变样。影视选集不走这套偏好。
    val chapterDirectory = displayUnit == "章" || displayUnit == "话"
    val context = LocalContext.current
    val directoryPrefs = remember(context) {
        context.getSharedPreferences("chapter_directory_v1", android.content.Context.MODE_PRIVATE) }
    var toolsExpanded by rememberSaveable(stateKey) { mutableStateOf(true) }
    val keyboard = LocalFocusManager.current
    var browseGroup by rememberSaveable(stateKey) { mutableIntStateOf(selectedGroup) }
    var reversed by rememberSaveable(stateKey) {
        mutableStateOf(chapterDirectory && directoryPrefs.getBoolean("reversed", false)) }
    var listMode by rememberSaveable(stateKey) {
        mutableStateOf(if (chapterDirectory) directoryPrefs.getBoolean("list_mode", preferList) else preferList) }
    var query by rememberSaveable(stateKey) { mutableStateOf("") }
    var searchOpen by rememberSaveable(stateKey) { mutableStateOf(focusSearch) }
    var manualSize by rememberSaveable(stateKey) {
        mutableIntStateOf(if (chapterDirectory) directoryPrefs.getInt("segment_size", 0) else 0) }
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
        val panelMaxWidth = maxWidth
        val fontScale = density.fontScale
        val compact = SelectionPresentation.compactHeight(maxHeight.value, fontScale)
        val imeVisible = WindowInsets.ime.getBottom(density) > 0
        LaunchedEffect(compact, imeVisible) { if (compact || imeVisible) toolsExpanded = false }
        val headerLimit = SelectionPresentation.toolsBudget(maxHeight.value).dp
        // 自由切换（哥哥原话）：章节目录一列/三列只认用户选择，长标题不再
        // 把三列强制打回一列；影视选集保留原自适应。
        val titleList = if (chapterDirectory) listMode else SelectionPresentation.preferTitleList(listMode,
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
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .padding(start = YzSpace.page, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                YzWakeMark(height = 18.dp)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (searching && hits == null) "正在全目录搜索…"
                        else "${directory.size} $displayUnit" +
                            if (searching) " · 搜索结果" else " · ${if (reversed) "倒序" else "正序"}",
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("search"), "搜索全部线路或卷册", { searchOpen = !searchOpen; if (!searchOpen) query = "" }, selected = searchOpen)
                SelectionIcon(if (toolsExpanded) dev.yingzhou.app.ui.appGlyph("collapse") else dev.yingzhou.app.ui.appGlyph("settings"),
                    if (toolsExpanded) "收起目录工具" else "展开线路、排序与分段工具", { toolsExpanded = !toolsExpanded }, selected = toolsExpanded)
                if (onClose != null) SelectionIcon(dev.yingzhou.app.ui.appGlyph("close"), "收起$title", onClose)
            }
            if (searchOpen) MediaQuery(query, { query = it.take(120) }, "搜索名称、卷册或原始序号",
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).focusRequester(searchFocus))
            // 目录顶部收紧（2026-12-26 哥哥真机“过高”）：标题行 48 +
            // 线路行（线路/定位/跳号同行）48 + 分段行（正倒序/视图/分段/每段同行）48，
            // 不再标题、线路、工具、分段四层堆叠。
            if (toolsExpanded) Column(Modifier.fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 2.dp)
                .clip(YzShape.prowCard)
                .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                .border(1.dp, yzEdgeBrush(LocalThemeDark.current, colors.primary,
                    colors.outlineVariant), YzShape.prowCard)
                .heightIn(max = headerLimit).verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SelectionSourceRow(groups, safeGroup, onSelect = {
                    keyboard.clearFocus(); browseGroup = it; query = ""; page = 0; anchor = SelectionAddress(it, 0)
                }, modifier = Modifier.weight(1f), unit = displayUnit, heading = "线路 / 卷册")
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("locate"), "定位当前$displayUnit", {
                    keyboard.clearFocus(); query = ""; browseGroup = selectedGroup
                    anchor = SelectionAddress(selectedGroup, selectedEpisode); locate++
                }, enabled = groups.getOrNull(selectedGroup)?.episodes?.getOrNull(selectedEpisode) != null)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("number"), "输入原始序号跳转", { jumpOpen = true }, enabled = count > 0)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                dev.yingzhou.app.ui.YzChip(if (reversed) "倒序" else "正序", selected = reversed,
                    onClick = { reversed = !reversed
                        if (chapterDirectory) directoryPrefs.edit().putBoolean("reversed", reversed).apply() })
                if (chapterDirectory) {
                    dev.yingzhou.app.ui.YzChip("一列", selected = listMode, onClick = {
                        listMode = true; directoryPrefs.edit().putBoolean("list_mode", true).apply() })
                    dev.yingzhou.app.ui.YzChip("三列", selected = !listMode, onClick = {
                        listMode = false; directoryPrefs.edit().putBoolean("list_mode", false).apply() })
                } else SelectionIcon(if (listMode) dev.yingzhou.app.ui.appGlyph("grid") else dev.yingzhou.app.ui.appGlyph("list"),
                    if (listMode) "切换网格" else "切换完整标题列表", { listMode = !listMode }, selected = listMode)
                if (pages > 1) {
                    LazyRow(Modifier.weight(1f), state = rangeList, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(pages, key = { it }) { index ->
                            val part = SelectionRules.range(directory.size, index, size)
                            val first = directory.addressAt(part.first, reversed)
                            val last = directory.addressAt(part.last, reversed)
                            val label = if (searching) "结果 ${part.first + 1}–${part.last + 1}"
                                else "${first.episode + 1}–${last.episode + 1}"
                            dev.yingzhou.app.ui.YzChip(label, selected = index == safePage,
                                onClick = { page = index; keyboard.clearFocus() })
                        }
                    }
                } else Spacer(Modifier.weight(1f))
                // 每段多少恒显（单段时也要能改，改完立刻重新分段）。
                var sizeMenu by remember { mutableStateOf(false) }
                Box {
                    YzGhostButton("每段 $size", onClick = { sizeMenu = true })
                    DropdownMenu(expanded = sizeMenu, onDismissRequest = { sizeMenu = false }) {
                        DropdownMenuItem(text = { Text("自动密度" + if (manualSize == 0) " ✓" else "") },
                            onClick = { manualSize = 0; sizeMenu = false
                                if (chapterDirectory) directoryPrefs.edit().putInt("segment_size", 0).apply() })
                        listOf(50, 100, 200).forEach { value ->
                            DropdownMenuItem(text = { Text("每段 $value 项" + if (manualSize == value) " ✓" else "") },
                                onClick = { manualSize = value; sizeMenu = false; page = 0
                                    if (chapterDirectory) directoryPrefs.edit().putInt("segment_size", value).apply() })
                        }
                    }
                }
            }
            val loaded = groups.sumOf { it.episodes.size }
            if (declaredCount != null && declaredCount != loaded) Text(
                "源标注 $declaredCount $displayUnit · 已载入 $loaded 项，以实际目录为准",
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (searching) Text(if (hits == null) "正在搜索全部目录…" else "全目录匹配 ${directory.size} 项 · 保留原序号",
                Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!toolsExpanded) Row(Modifier.fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 2.dp)
                .clip(YzShape.prowControl)
                .background(yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
                .border(1.dp, yzEdgeBrush(LocalThemeDark.current, colors.primary,
                    colors.outlineVariant), YzShape.prowControl)
                .heightIn(min = 48.dp).padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                YzWakeMark(height = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text("${if (reversed) "倒序" else "正序"} · ${directory.size} $displayUnit",
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold, color = colors.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("left"), "上一段", { page = (safePage - 1).coerceAtLeast(0) }, enabled = safePage > 0)
                Box(Modifier.clip(YzShape.prowBadge)
                    .background(colors.primaryContainer.copy(alpha = .75f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text("${if (pages == 0) 0 else safePage + 1}/$pages",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold, color = colors.primary, maxLines = 1)
                }
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("chevron"), "下一段", { page = (safePage + 1).coerceAtMost((pages - 1).coerceAtLeast(0)) }, enabled = safePage + 1 < pages)
                SelectionIcon(dev.yingzhou.app.ui.appGlyph("locate"), "定位当前$displayUnit", {
                    keyboard.clearFocus(); query = ""; browseGroup = selectedGroup
                    anchor = SelectionAddress(selectedGroup, selectedEpisode); locate++
                }, enabled = groups.getOrNull(selectedGroup)?.episodes?.getOrNull(selectedEpisode) != null)
            }
            Spacer(Modifier.height(2.dp))
            if (directory.size == 0) Box(Modifier.fillMaxWidth().weight(1f)
                .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                InlineEmptyState(
                    when { searching && hits == null -> "正在查找…"
                        searching -> "没有匹配项"
                        else -> "当前线路或卷册暂无目录" },
                    when { searching && hits == null -> "正在全目录搜索，请稍候。"
                        searching -> "试试名称或原始序号，或清空搜索看全部目录。"
                        else -> "换一条线路或卷册，或稍后重试。" },
                    icon = dev.yingzhou.app.ui.appGlyph(if (searching) "search" else "list"),
                    actionLabel = if (searching && hits != null) "清空搜索" else "",
                    onAction = if (searching && hits != null) ({ keyboard.clearFocus(); query = "" }) else null)
            } else if (titleList) LazyColumn(Modifier.fillMaxWidth().weight(1f), state = list,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
                items(window.count(), key = { offset -> directory.addressAt(window.first + offset, reversed).let { "${it.group}:${it.episode}" } },
                    contentType = { "selection-list" }) { offset ->
                    val address = directory.addressAt(window.first + offset, reversed)
                    SelectionEntry(groups, address, selectedGroup, selectedEpisode, displayUnit, searching, true, onSelect)
                }
            } else LazyVerticalGrid(
                // 章节/话数目录固定三列等高（宽屏四列防格子过宽）；影视集号仍自适应多列。
                columns = if (displayUnit == "章" || displayUnit == "话")
                    GridCells.Fixed(if (panelMaxWidth.value > 640f) 4 else SelectionPresentation.CHAPTER_GRID_COLUMNS)
                else GridCells.Adaptive((SelectionPresentation.GRID_CELL_DP * fontScale.coerceAtLeast(1f)).dp),
                modifier = Modifier.fillMaxWidth().weight(1f), state = grid,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
                verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap)) {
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

/**
 * 集数格（夜航）：选中 = 船头形主色渐变面 + 色影 + 白字（形状与面色双信号），
 * 未选中 = 静默玻璃面 + 渐变描边，按压弹性回弹；无地址格降透明且不可点。
 * 网格格等高（2026-12-26）：固定高随字号缩放，标题两行封顶省略占满上部，
 * 序号单行固定贴底，一行/两行标题的格子不再高低不一。
 */
@Composable
fun SelectionCell(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    subtitle: String? = null, list: Boolean = false, compactNumber: Boolean = false, unit: String = "集",
    enabled: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalThemeDark.current
    val display = if (compactNumber) episodeDisplayLabel(name, unit) else name
    val shape = if (list) YzShape.prowControl else YzShape.prowCard
    val source = remember { MutableInteractionSource() }
    val fontScale = LocalDensity.current.fontScale
    Box(
        modifier.fillMaxWidth()
            .then(if (list) Modifier.heightIn(min = 52.dp)
                else Modifier.height((SelectionPresentation.CELL_HEIGHT_DP *
                    fontScale.coerceIn(1f, 1.3f)).dp))
            .alpha(if (enabled) 1f else .5f)
            .then(if (enabled) Modifier.yzPressScale(source, .96f) else Modifier)
            .then(if (selected && enabled) Modifier.shadow(YzElevation.selected, shape,
                clip = false,
                ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
            .clip(shape)
            .background(if (selected) yzSelectedBrush(colors.primary)
                else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(1.dp, if (selected) yzSelectedEdgeBrush(colors.primary)
                else yzEdgeBrush(dark, colors.primary, colors.outlineVariant), shape)
            .clickable(interactionSource = source, enabled = enabled,
                indication = androidx.compose.material3.ripple(),
                role = Role.Button, onClick = onClick)
            .semantics {
                this.selected = selected
                contentDescription = name + if (selected) "，当前选择" else if (!enabled) "，暂无地址" else ""
            },
    ) {
        Box(Modifier.matchParentSize().background(yzSheenBrush(dark)))
        Row(Modifier.fillMaxWidth().then(if (list) Modifier else Modifier.fillMaxHeight())
            .padding(horizontal = if (list) 14.dp else 8.dp, vertical = if (list) 10.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (list) Arrangement.Start else Arrangement.Center) {
            Column(Modifier.weight(1f, fill = list)
                    .then(if (list) Modifier else Modifier.fillMaxHeight()),
                horizontalAlignment = if (list) Alignment.Start else Alignment.CenterHorizontally) {
                Text(display,
                    modifier = if (list) Modifier else Modifier.weight(1f),
                    style = if (list) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        selected -> colors.onPrimary
                        !enabled -> colors.outline
                        else -> colors.onSurface
                    },
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textAlign = if (list) androidx.compose.ui.text.style.TextAlign.Start
                        else androidx.compose.ui.text.style.TextAlign.Center)
                if (subtitle != null) Text(subtitle, Modifier.padding(top = 3.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) colors.onPrimary.copy(alpha = .85f)
                        else colors.onSurfaceVariant)
            }
            if (selected && list) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(30.dp).clip(YzShape.prowBadge)
                    .background(Color.White.copy(alpha = .20f)),
                    contentAlignment = Alignment.Center) {
                    Icon(dev.yingzhou.app.ui.appGlyph("check"), null,
                        Modifier.size(16.dp), tint = colors.onPrimary)
                }
            }
        }
    }
}

/**
 * 选集工具键：船头玻璃座 + 按压回弹 + 禁用降透明（旧版裸 IconButton
 * 在面板背景上看不出是键、禁用态也无区别）。selected 时座面转主色容器。
 */
@Composable
internal fun SelectionIcon(icon: ImageVector, label: String, click: () -> Unit,
    enabled: Boolean = true, selected: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalThemeDark.current
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(48.dp)
            // 触控全 48：clickable 须在 padding(3) 之前，否则热区只剩 42（座面视觉仍 42）。
            .clickable(interactionSource = source, enabled = enabled,
                indication = null, role = Role.Button, onClick = click)
            .padding(3.dp)
            .alpha(if (enabled) 1f else .45f)
            .then(if (enabled) Modifier.yzPressScale(source, .92f) else Modifier)
            .then(if (selected && enabled) Modifier.shadow(YzElevation.selected,
                YzShape.prowControl, clip = false,
                ambientColor = colors.primary.copy(alpha = YzAlpha.glow),
                spotColor = colors.primary.copy(alpha = YzAlpha.glow)) else Modifier)
            .clip(YzShape.prowControl)
            .background(if (selected) Brush.linearGradient(listOf(
                    colors.primaryContainer.copy(alpha = .92f),
                    colors.primaryContainer.copy(alpha = .55f)))
                else yzQuietBrush(colors.surfaceContainerHigh, colors.surfaceContainer))
            .border(1.dp, if (selected) yzSelectedEdgeBrush(colors.primary)
                else yzEdgeBrush(dark, colors.primary, colors.outlineVariant), YzShape.prowControl)
            .semantics { contentDescription = label; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().background(yzSheenBrush(dark)))
        Icon(icon, null, Modifier.size(dev.yingzhou.app.ui.YzIcon.standard),
            tint = if (selected) colors.primary else colors.onSurfaceVariant)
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
            isError = input.isNotEmpty() && !valid, shape = YzShape.prowControl,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { if (valid) jump(number!! - 1) }), colors = yzOutlinedTextFieldColors())
    }, confirmButton = {
        YzPrimaryButton("定位", onClick = { if (valid) jump(number!! - 1) }, enabled = valid)
    }, dismissButton = { YzGhostButton("取消", onClick = onDismiss) })
}
