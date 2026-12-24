package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import dev.yingzhou.app.ui.rememberYzTapHaptic
import dev.yingzhou.app.ui.yzPressScale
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

/**
 * 选集形状语言（优化41）：集格/集行统一 12dp 圆角，线路/分段
 * 这类切换控件用全圆 pill。旧船头形不对称圆角在每个元素上重复
 * 出现只剩噪音，且选中态三处三种画法（线路浅底+圆点、分段实心、
 * 集格实心）层级混乱；新版选中语言分级：线路与当前集实心
 * primary（主），分段 primaryContainer（次）。
 */
private val episodeCellShape = RoundedCornerShape(12.dp)
private val episodePillShape = RoundedCornerShape(50)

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
    // 五形态骨架：选集单元高按形态（短剧 52 / 其余 56）；列数保留既有
    // 紧凑口径（EpisodeLayoutRules.gridColumns 封顶 8 列），不缩水。
    form: dev.yingzhou.app.ui.upgrade20261224.PlaybackForm =
        dev.yingzhou.app.ui.upgrade20261224.PlaybackForm.LONG_VIDEO_NATIVE,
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
                Text(
                    "选集", fontSize = 19.sp, lineHeight = 24.sp,
                    fontWeight = FontWeight.Bold,
                )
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
                    minHeightDp = dev.yingzhou.app.ui.upgrade20261224.PlayerSkeleton
                        .episodeCellHeightDp(form),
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
                contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(
                    segmentEpisodes,
                    key = { offset, _ -> range.first + offset },
                ) { offset, episode ->
                    val index = range.first + offset
                    Column {
                        EpisodeRow(
                            index = index, name = episode.name,
                            selected = safeGroup == selectedGroup && index == selectedEpisode,
                            enabled = episode.url.isNotBlank(),
                            onClick = { onSelect(safeGroup, index) },
                        )
                    }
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
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val chunked = segmentEpisodes.chunked(columns)
                    items(chunked.size, key = { it }) { rowIndex ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chunked[rowIndex].forEachIndexed { col, episode ->
                                val index = range.first + rowIndex * columns + col
                                EpisodeCell(
                                    name = episode.name, index = index,
                                    selected = safeGroup == selectedGroup && index == selectedEpisode,
                                    enabled = episode.url.isNotBlank(),
                                    onClick = { onSelect(safeGroup, index) },
                                    modifier = Modifier.weight(1f),
                                    minHeightDp = dev.yingzhou.app.ui.upgrade20261224
                                        .PlayerSkeleton.episodeCellHeightDp(form),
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

/** 分段横滑条：集数不超过一段时不显示。次级选中态（容器色），不与线路抢层级。 */
@Composable
internal fun EpisodeSegmentRow(total: Int, segment: Int, onSegment: (Int) -> Unit) {
    val segments = EpisodeLayoutRules.segmentCount(total)
    if (segments <= 1) return
    val state = rememberLazyListState()
    LaunchedEffect(segment) { state.scrollToItem(segment.coerceIn(0, segments - 1)) }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(segments, key = { it }) { index ->
            val selected = index == segment
            val interaction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onSegment(index) },
                interactionSource = interaction,
                shape = episodePillShape,
                // 次选中：实心主色无徽标，不与线路/当前集抢层级；
                // 未选不透明底，抽屉内不透底。
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (selected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                // 优化53：分段 pill 视觉高即触控高 48（旧 36 靠最小
                // 交互尺寸撑触控、视觉与线路 pill 不齐）。
                modifier = Modifier.heightIn(min = PlayerFunctionLayoutRules
                    .SEGMENT_PILL_MIN_HEIGHT.dp).yzPressScale(interaction, .94f).semantics {
                    this.selected = selected
                    contentDescription = "第 ${EpisodeLayoutRules.segmentLabel(total, index)} 集"
                },
            ) {
                Box(
                    Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        EpisodeLayoutRules.segmentLabel(total, index),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/**
 * 线路横滑 pill（带集数）：主级选中态实心 primary，与当前集同语言；
 * 详情页共用同一行，两处线路长相一致。集数是真实数据才显示。
 */
@Composable
internal fun PlayerSourceRow(groups: List<PlayGroup>, selected: Int, onSelect: (Int) -> Unit) {
    if (groups.isEmpty()) return
    val state = rememberLazyListState()
    LaunchedEffect(selected) {
        if (selected in groups.indices) state.scrollToItem(selected)
    }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(groups, key = { index, _ -> index }) { index, group ->
            val isSelected = index == selected
            val interaction = remember { MutableInteractionSource() }
            Surface(
                onClick = { onSelect(index) },
                interactionSource = interaction,
                shape = episodePillShape,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.heightIn(min = PlayerFunctionLayoutRules
                    .SOURCE_PILL_MIN_HEIGHT.dp).yzPressScale(interaction, .96f)
                    .semantics { this.selected = isSelected },
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    // 主选中：实心主色 + ✓，与单选行同一语言。
                    if (isSelected) Icon(
                        dev.yingzhou.app.ui.appGlyph("check"), null,
                        Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onPrimary)
                    Text(
                        group.name.ifBlank { "线路${index + 1}" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    if (group.episodes.isNotEmpty()) Text(
                        "${group.episodes.size}集",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary.copy(alpha = .78f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .85f)
                        },
                        maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

/** 集格：数字集专用，高 48dp；当前集实心 + 底部小点，不靠描边。 */
@Composable
internal fun EpisodeCell(
    name: String, index: Int, selected: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    // 选中/不可播标记文案：播放页默认「正在播放/暂无地址」；详情页传「续播/不可播」，
    // 详情页不显示播放地址信息、也不冒充正在播放。
    selectedTag: String? = "正在播放", disabledTag: String = "不可播",
    minHeightDp: Int = dev.yingzhou.app.ui.upgrade20261224.PlayerSkeleton
        .episodeCellHeightDp(
            dev.yingzhou.app.ui.upgrade20261224.PlaybackForm.LONG_VIDEO_NATIVE),
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val tapHaptic = rememberYzTapHaptic()
    Surface(
        onClick = { tapHaptic(); onClick() }, enabled = enabled,
        interactionSource = interaction,
        shape = episodeCellShape,
        color = if (selected) colors.primary else colors.surfaceContainerHigh,
        contentColor = when {
            selected -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = modifier.heightIn(min = minHeightDp.dp)
            .yzPressScale(interaction, .92f).semantics {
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
            // 优化53：当前集实心主色 + 右上 ✓ 徽标（旧底部小点太弱）。
            if (selected) Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp)
                    .size(16.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(colors.onPrimary),
                contentAlignment = Alignment.Center) {
                Icon(dev.yingzhou.app.ui.appGlyph("check"), null,
                    Modifier.size(11.dp), tint = colors.primary)
            }
        }
    }
}

/**
 * 集行：长标题集用。扁平列表（透明底 + 分隔线由调用方加），
 * 当前集浅色底 + 左侧主色竖条 + 「播放中」实心小 pill，
 * 不再每行一张带序号徽标盒的卡片。
 */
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
        shape = episodeCellShape,
        // 优化53：当前集行实心主色（旧 12% 浅底与集格实心两套语言），
        // 未选不透明容器底，行高与单选行统一 56。
        color = if (selected) colors.primary
            else colors.surfaceContainerLow,
        contentColor = when {
            selected -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = modifier.fillMaxWidth().heightIn(min = PlayerFunctionLayoutRules
            .EPISODE_ROW_MIN_HEIGHT.dp)
            .yzPressScale(interaction, .985f).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) selectedTag?.let { "，$it" }.orEmpty()
                else if (!enabled) "，$disabledTag" else ""
        },
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(2.dp))
            Text(
                String.format(java.util.Locale.ROOT, "%02d", index + 1),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                modifier = Modifier.width(34.dp),
            )
            Text(
                name.ifBlank { "第 ${index + 1} 集" },
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (selected && selectedTag != null) {
                Spacer(Modifier.width(8.dp))
                Surface(shape = episodePillShape, color = colors.onPrimary,
                    contentColor = colors.primary) {
                    Text(
                        "✓ $selectedTag",
                        Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1, softWrap = false,
                    )
                }
            } else if (!enabled) {
                Spacer(Modifier.width(8.dp))
                Text(
                    disabledTag,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.outline,
                    maxLines = 1, softWrap = false,
                )
            }
        }
    }
}
