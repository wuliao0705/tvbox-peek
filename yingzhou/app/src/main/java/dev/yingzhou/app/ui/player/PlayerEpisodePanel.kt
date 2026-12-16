package dev.yingzhou.app.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.ui.selection.episodeDisplayLabel

/**
 * 选集新布局（用户反馈旧版「大按钮网格没变样」后重做）：
 * 线路横滑 chips → 分段横滑（每段 30 集：1–30 / 31–60 …）→ 本段紧凑区。
 * 数字集用小格（52×40dp，一行多集），长标题用紧凑行（序号徽标+标题+播放中标记），
 * 单集（如正片/852P）也只是小 chip，不再撑成半屏大按钮。
 */
object EpisodeLayoutRules {
    const val SEGMENT_SIZE = 30

    /** 总集数 -> 段数（0 集为 0 段）。 */
    fun segmentCount(total: Int): Int =
        if (total <= 0) 0 else (total + SEGMENT_SIZE - 1) / SEGMENT_SIZE

    /** 第 segment 段的集序号区间（闭区间），越界钳到最后一段。 */
    fun segmentRange(total: Int, segment: Int): IntRange {
        if (total <= 0) return IntRange.EMPTY
        val safe = segment.coerceIn(0, segmentCount(total) - 1)
        val start = safe * SEGMENT_SIZE
        return start..minOf(start + SEGMENT_SIZE, total) - 1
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
    LaunchedEffect(selectedGroup, selectedEpisode) {
        browseGroup = selectedGroup
        segment = EpisodeLayoutRules.segmentOf(selectedEpisode)
    }
    val range = EpisodeLayoutRules.segmentRange(episodes.size, segment)
    val segmentEpisodes = if (range.isEmpty()) emptyList() else episodes.subList(range.first, range.last + 1)
    val rows = EpisodeLayoutRules.useRows(segmentEpisodes.map { it.name })
    Column(modifier.fillMaxSize().background(dev.yingzhou.app.ui.medialist.mediaReadingColor())) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "选集", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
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
            IconButton(onClick = onClose) {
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
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .35f))
        if (episodes.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    "当前线路暂无选集", Modifier.padding(20.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
            }
        } else if (rows) {
            val listState = rememberLazyListState()
            LaunchedEffect(safeGroup, segment, selectedEpisode) {
                val within = selectedEpisode - range.first
                if (safeGroup == selectedGroup && within in segmentEpisodes.indices) {
                    listState.scrollToItem(within)
                }
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f), state = listState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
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
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val chunked = segmentEpisodes.chunked(6)
                items(chunked.size, key = { it }) { rowIndex ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        chunked[rowIndex].forEachIndexed { col, episode ->
                            val index = range.first + rowIndex * 6 + col
                            EpisodeCell(
                                name = episode.name, index = index,
                                selected = safeGroup == selectedGroup && index == selectedEpisode,
                                enabled = episode.url.isNotBlank(),
                                onClick = { onSelect(safeGroup, index) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(6 - chunked[rowIndex].size) {
                            Spacer(Modifier.weight(1f))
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(segments, key = { it }) { index ->
            val selected = index == segment
            Surface(
                onClick = { onSegment(index) },
                shape = RoundedCornerShape(999.dp),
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
                modifier = Modifier.height(32.dp).semantics {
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(groups, key = { index, _ -> index }) { index, group ->
            val isSelected = index == selected
            Surface(
                onClick = { onSelect(index) },
                shape = RoundedCornerShape(999.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f)
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.height(34.dp).semantics { this.selected = isSelected },
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        group.name.ifBlank { "线路${index + 1}" },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 160.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${group.episodes.size}集",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) colors.primary else colors.surfaceVariant.copy(alpha = .45f),
        contentColor = when {
            selected -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = modifier.height(40.dp).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) "，正在播放" else if (!enabled) "，暂无地址" else ""
        },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                EpisodeLayoutRules.cellLabel(name, index),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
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
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(10.dp),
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
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) "，正在播放" else if (!enabled) "，暂无地址" else ""
        },
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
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
                        "${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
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
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "播放中",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                )
            } else if (!enabled) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "暂无地址",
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
    Surface(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) colors.primary else colors.surfaceVariant.copy(alpha = .45f),
        contentColor = when {
            selected -> colors.onPrimary
            !enabled -> colors.outline
            else -> colors.onSurface
        },
        modifier = Modifier.height(36.dp).widthIn(min = 52.dp, max = 168.dp).semantics {
            this.selected = selected
            contentDescription = name.ifBlank { "第 ${index + 1} 集" } +
                if (selected) "，正在播放" else if (!enabled) "，暂无地址" else ""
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
