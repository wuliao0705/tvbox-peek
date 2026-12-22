package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.ui.selection.episodeDisplayLabel

/** 「映舟·夜航」选集私有船头形：集格/线路/分段同母题。 */
private val episodeBowCell = RoundedCornerShape(
    topStart = 16.dp, topEnd = 6.dp, bottomEnd = 16.dp, bottomStart = 6.dp)
private val episodeBowChip = RoundedCornerShape(
    topStart = 18.dp, topEnd = 7.dp, bottomEnd = 18.dp, bottomStart = 7.dp)

/**
 * 选集新布局（用户反馈旧版「大按钮网格没变样」后重做）：
 * 线路横滑 chips → 分段横滑（每段 30 集：1–30 / 31–60 …）→ 本段紧凑区。
 * 数字集用小格（八列×36dp，一行多集），长标题用紧凑行（序号徽标+标题+播放中标记），
 * 单集（如正片/852P）也只是小 chip，不再撑成半屏大按钮。
 */
object EpisodeLayoutRules {
    const val SEGMENT_SIZE = 30
    const val GRID_COLUMNS = 8

    /** 总集数 -> 段数（0 集为 0 段）。 */
    fun segmentCount(total: Int): Int =
        if (total <= 0) 0 else 1 + (total - 1) / SEGMENT_SIZE

    /** 第 segment 段的集序号区间（闭区间），越界钳到最后一段。 */
    fun segmentRange(total: Int, segment: Int): IntRange {
        if (total <= 0) return IntRange.EMPTY
        val safe = segment.coerceIn(0, segmentCount(total) - 1)
        val start = safe * SEGMENT_SIZE
        return start until start + minOf(SEGMENT_SIZE, total - start)
    }

    fun segmentOf(episode: Int): Int = if (episode < 0) 0 else episode / SEGMENT_SIZE

    /** 段标签：按集序号显示「1–30」，单段不显示分段条。 */
    fun segmentLabel(total: Int, segment: Int): String {
        val range = segmentRange(total, segment)
        return if (range.isEmpty()) "" else "${range.first + 1}–${range.last + 1}"
    }

    /** 本段是否走紧凑行（长标题）：任一集名不是纯数字/短标签就用行，避免截断。 */
    fun useRows(names: List<String>): Boolean = names.any { name ->
        val label = episodeDisplayLabel(name, "集")
        label.isEmpty() || !label.all(Char::isDigit)
    }

    /**
     * 详情页预览是否应自动展开：选中集必须在本段内且落在预览之外。
     * 旧判断只看 selectedOffset>=previewLimit：续播第95集时手动浏览
     * 第1段，offset=94 也展开整段；同段内续播集后到又不展开、标记被截。
     */
    fun shouldAutoExpand(selectedEpisode: Int, range: IntRange, previewLimit: Int): Boolean =
        selectedEpisode in range && selectedEpisode - range.first >= previewLimit

    /**
     * 全部选集列表定位目标（段内序号）：浏览的正是播放线路且当前集在本段
     * 才定位当前集，否则回段首（旧版长标题切到非播放段继承上段滚动位，
     * 数字格则从不定位、当前集常在视口外）。
     */
    fun scrollTarget(
        browsingSelectedGroup: Boolean, selectedEpisode: Int, range: IntRange,
    ): Int {
        val within = selectedEpisode - range.first
        return if (browsingSelectedGroup && selectedEpisode in range) within else 0
    }

    /**
     * 数字格列数：按可用宽/字体缩放/最大集号位数算（与详情页同口径：
     * 38dp 基宽+6dp 间距、常规屏 8 列封顶）。旧版固定 8 列，小窗/大字体/
     * 三位以上集号时格宽被压到截断数字。位数每多一位基宽 +11dp
     * （15sp 等宽数字约 9dp + 内边距），字体缩放同比例放大基宽。
     */
    fun gridColumns(availableWidthDp: Float, fontScale: Float, maxLabelLength: Int): Int {
        if (availableWidthDp <= 0f) return GRID_COLUMNS
        val digits = maxLabelLength.coerceIn(1, 6)
        val cellWidth = maxOf(38f, 14f + digits * 11f) * fontScale.coerceIn(1f, 2f)
        return ((availableWidthDp + 6f) / (cellWidth + 6f)).toInt()
            .coerceIn(1, GRID_COLUMNS)
    }

    /** 数字格列表以行为 item：段内序号换算行号（列数随宽度变化）。 */
    fun gridRowTarget(
        browsingSelectedGroup: Boolean, selectedEpisode: Int, range: IntRange,
        columns: Int = GRID_COLUMNS,
    ): Int = scrollTarget(browsingSelectedGroup, selectedEpisode, range) /
        columns.coerceAtLeast(1)

    /** 小格显示文案：数字集只显示数字，其余原名。 */
    fun cellLabel(name: String, index: Int): String {
        val label = episodeDisplayLabel(name, "集")
        return when {
            label.isNotEmpty() && label.all(Char::isDigit) -> label
            name.isNotBlank() -> name
            else -> "${index + 1}"
        }
    }
}

/** 全部选集面板：线路/分段/紧凑集区，宿主决定容器（内嵌页或对话框）。 */
@Composable
fun PlayerEpisodePanel(
    groups: List<PlayGroup>, selectedGroup: Int, selectedEpisode: Int,
    onSelect: (Int, Int) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var browseGroup by rememberSaveable(selectedGroup) { mutableIntStateOf(selectedGroup) }
    val safeGroup = browseGroup.coerceIn(0, groups.lastIndex.coerceAtLeast(0))
    val episodes = groups.getOrNull(safeGroup)?.episodes.orEmpty()
    var segment by rememberSaveable(safeGroup, episodes.size) {
        mutableIntStateOf(
            if (safeGroup == selectedGroup) EpisodeLayoutRules.segmentOf(selectedEpisode) else 0,
        )
    }
    // 播放集变化（自动下一集）只在正浏览播放线路时跟段；用户在看其他
    // 线路时不把人拽回去。切回播放线路时跟到当前集所在段。
    LaunchedEffect(selectedEpisode, browseGroup, selectedGroup) {
        if (browseGroup == selectedGroup) {
            segment = EpisodeLayoutRules.segmentOf(selectedEpisode)
        }
    }
    val range = EpisodeLayoutRules.segmentRange(episodes.size, segment)
    val segmentEpisodes = if (range.isEmpty()) emptyList() else episodes.subList(range.first, range.last + 1)
    val rows = EpisodeLayoutRules.useRows(segmentEpisodes.map { it.name })
    Column(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("01", fontFamily = FontFamily.Monospace, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold, color = colors.primary)
                    Text(
                        "选集", fontSize = 19.sp, lineHeight = 24.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    "共 ${episodes.size} 集" +
                        episodes.getOrNull(selectedEpisode)
                            ?.takeIf { safeGroup == selectedGroup }
                            ?.let { " · 正在播放 ${it.name}" }.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            val closeInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            IconButton(onClick = onClose, interactionSource = closeInteraction,
                modifier = Modifier.yzPressScale(closeInteraction, .9f)) {
                Icon(dev.yingzhou.app.ui.appGlyph("close"), "收起选集")
            }
        }
        if (groups.size > 1) {
            PlayerSourceRow(groups, safeGroup) { target ->
                browseGroup = target
                segment = if (target == selectedGroup) {
                    EpisodeLayoutRules.segmentOf(selectedEpisode)
                } else {
                    0
                }
            }
        }
        EpisodeSegmentRow(episodes.size, segment) { segment = it }
        Spacer(Modifier.height(2.dp))
        if (episodes.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    "当前线路暂无选集", Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        } else if (episodes.size == 1) {
            // 单集与详情页一致只占一个紧凑小格（旧版非数字单集走整行、
            // 数字单集只占六分之一宽，两处不一致）。
            val episode = episodes[0]
            Box(
                Modifier.fillMaxWidth().weight(1f)
                    .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 10.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                EpisodeCell(
                    name = episode.name, index = 0,
                    selected = safeGroup == selectedGroup && selectedEpisode == 0,
                    enabled = episode.url.isNotBlank(),
                    onClick = { onSelect(safeGroup, 0) },
                    modifier = Modifier.width(120.dp),
                )
            }
        } else if (rows) {
            val listState = rememberLazyListState()
            LaunchedEffect(safeGroup, selectedGroup, segment, selectedEpisode, episodes.size) {
                listState.scrollToItem(EpisodeLayoutRules.scrollTarget(
                    safeGroup == selectedGroup, selectedEpisode, range))
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f), state = listState,
                contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    segmentEpisodes,
                    key = { offset, _ -> range.first + offset },
                ) { offset, episode ->
                    val index = range.first + offset
                    EpisodeRow(
                        index = index, name = episode.name,
                        selected = safeGroup == selectedGroup && index == selectedEpisode,
                        enabled = episode.url.isNotBlank(),
                        onClick = { onSelect(safeGroup, index) },
                    )
                }
            }
        } else {
            // 数字集：紧凑小格流式排布（不用 LazyVerticalGrid 大格）。
            // 列数按可用宽/字体/最大集号位数算，小窗自动减列不截断数字。
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val columns = EpisodeLayoutRules.gridColumns(
                    availableWidthDp = maxWidth.value -
                        dev.yingzhou.app.ui.YzSpace.page.value * 2,
                    fontScale = LocalDensity.current.fontScale,
                    maxLabelLength = segmentEpisodes.maxOfOrNull {
                        EpisodeLayoutRules.cellLabel(it.name, 0).length
                    } ?: 1,
                )
                val gridState = rememberLazyListState()
                LaunchedEffect(
                    safeGroup, selectedGroup, segment, selectedEpisode,
                    episodes.size, columns,
                ) {
                    gridState.scrollToItem(EpisodeLayoutRules.gridRowTarget(
                        safeGroup == selectedGroup, selectedEpisode, range, columns))
                }
                LazyColumn(
                    Modifier.fillMaxSize(), state = gridState,
                    contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val chunked = segmentEpisodes.chunked(columns)
                    items(chunked.size, key = { it }) { rowIndex ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            chunked[rowIndex].forEachIndexed { col, episode ->
                                val index = range.first + rowIndex * columns + col
                                EpisodeCell(
                                    name = episode.name, index = index,
                                    selected = safeGroup == selectedGroup && index == selectedEpisode,
                                    enabled = episode.url.isNotBlank(),
                                    onClick = { onSelect(safeGroup, index) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columns - chunked[rowIndex].size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 分段横滑条：集数不超过一段时不显示。 */
@Composable
internal fun EpisodeSegmentRow(total: Int, segment: Int, onSegment: (Int) -> Unit) {
    val segments = EpisodeLayoutRules.segmentCount(total)
    if (segments <= 1) return
    val state = rememberLazyListState()
    LaunchedEffect(segment) { state.scrollToItem(segment.coerceIn(0, segments - 1)) }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(segments, key = { it }) { index ->
            val selected = index == segment
            val interaction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onSegment(index) },
                interactionSource = interaction,
                shape = episodeBowChip,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f)
                },
                contentColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.minimumInteractiveComponentSize().heightIn(min = 40.dp).yzPressScale(interaction, .94f).semantics {
                    this.selected = selected
                    contentDescription = "第 ${EpisodeLayoutRules.segmentLabel(total, index)} 集"
                },
            ) {
                Box(
                    Modifier.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        EpisodeLayoutRules.segmentLabel(total, index),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** 线路横滑 chips（带集数），替代旧的长 chip 轨/下拉。 */
@Composable
internal fun PlayerSourceRow(groups: List<PlayGroup>, selected: Int, onSelect: (Int) -> Unit) {
    if (groups.isEmpty()) return
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        if (selected in groups.indices) state.scrollToItem(selected)
    }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(groups, key = { index, _ -> index }) { index, group ->
            val isSelected = index == selected
            val interaction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onSelect(index) },
                interactionSource = interaction,
                shape = episodeBowChip,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = .16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .38f)
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = .65f)
                    else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .38f)),
                modifier = Modifier.minimumInteractiveComponentSize().height(44.dp).yzPressScale(interaction, .96f)
                    .semantics { this.selected = isSelected },
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (isSelected) Box(
                        Modifier.size(6.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(MaterialTheme.colorScheme.primary))
                    Text(
                        group.name.ifBlank { "线路${index + 1}" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    Text(
                        "${group.episodes.size}集",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .8f),
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

/** 紧凑小格：数字集专用，高 40dp，不再是大按钮。 */
@Composable
internal fun EpisodeCell(
    name: String, index: Int, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    // 选中/不可播标记文案：播放页默认「正在播放/暂无地址」；详情页传「续播/不可播」，
    // 详情页不显示播放地址信息、也不冒充正在播放。
    selectedTag: String? = "正在播放", disabledTag: String = "不可播",
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    Surface(
        onClick = { tapHaptic(); onClick() }, enabled = enabled,
        interactionSource = interaction,
        shape = episodeBowCell,
        border = if (selected) androidx.compose.foundation.BorderStroke(
            1.dp, colors.onPrimary.copy(alpha = .45f)) else null,
        color = if (selected) colors.primary else colors.surfaceVariant.copy(alpha = .45f),
        contentColor = when {
            selected -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = modifier.minimumInteractiveComponentSize().height(44.dp).yzPressScale(interaction, .92f).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) selectedTag?.let { "，$it" }.orEmpty()
                else if (!enabled) "，$disabledTag" else ""
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                EpisodeLayoutRules.cellLabel(name, index),
                fontFamily = FontFamily.Monospace, fontSize = 15.sp,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/** 紧凑行：长标题集用，序号徽标 + 标题 + 播放中标记，高 48dp。 */
@Composable
internal fun EpisodeRow(
    index: Int, name: String, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    selectedTag: String? = "播放中", disabledTag: String = "不可播",
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    Surface(
        onClick = { tapHaptic(); onClick() }, enabled = enabled,
        interactionSource = interaction,
        shape = episodeBowCell,
        color = if (selected) {
            colors.primaryContainer
        } else {
            colors.surfaceVariant.copy(alpha = .35f)
        },
        contentColor = when {
            selected -> colors.onPrimaryContainer
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp)
            .yzPressScale(interaction, .985f).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) selectedTag?.let { "，$it" }.orEmpty()
                else if (!enabled) "，$disabledTag" else ""
        },
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = episodeBowCell,
                color = if (selected) {
                    colors.primary
                } else {
                    colors.surfaceVariant.copy(alpha = .7f)
                },
                contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                modifier = Modifier.size(width = 36.dp, height = 28.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        String.format(java.util.Locale.ROOT, "%02d", index + 1),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                name.ifBlank { "第 ${index + 1} 集" },
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (selected && selectedTag != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    selectedTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                )
            } else if (!enabled) {
                Spacer(Modifier.width(8.dp))
                Text(
                    disabledTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.outline,
                )
            }
        }
    }
}

/** 概览页横滑紧凑 chip：单集也只是小 chip（高 36dp，宽随文案）。 */
@Composable
internal fun EpisodeChip(
    name: String, index: Int, selected: Boolean, onClick: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    Surface(
        onClick = { tapHaptic(); onClick() }, enabled = enabled,
        interactionSource = interaction,
        shape = episodeBowChip,
        color = if (selected) colors.primary else colors.surfaceVariant.copy(alpha = .45f),
        contentColor = when {
            selected -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = Modifier.minimumInteractiveComponentSize().heightIn(min = 44.dp).widthIn(min = 48.dp, max = 168.dp)
            .yzPressScale(interaction, .94f).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) "，正在播放" else if (!enabled) "，不可播" else ""
        },
    ) {
        Box(
            Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                EpisodeLayoutRules.cellLabel(name, index),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
