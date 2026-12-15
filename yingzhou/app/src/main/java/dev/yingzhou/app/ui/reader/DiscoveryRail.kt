package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.appearance.pageAppearanceColor

/** One Archive-style left-rail section over the source's own facets. */
internal data class DiscoveryRailSection(val title: String, val facetIndices: List<Int>)

/**
 * Group facets into the Archive rail buckets （频道 / 浏览 / 标签） by their own
 * titles; unknown facets keep their title under 浏览. Pure and unit-tested.
 */
internal fun discoveryRailSections(filters: DiscoveryFilters): List<DiscoveryRailSection> {
    if (filters.facets.isEmpty()) return emptyList()
    val channel = ArrayList<Int>(); val browse = ArrayList<Int>(); val tags = ArrayList<Int>(); val ranking = ArrayList<Int>()
    filters.facets.forEachIndexed { index, facet ->
        val title = facet.title
        when {
            listOf("榜", "推荐", "完本", "新书", "书友", "角色", "排行", "热门").any { title.contains(it) } -> ranking += index
            listOf("频道", "男生", "女生", "出版", "性别").any { title.contains(it) } -> channel += index
            listOf("标签", "tag", "风格", "题材").any { title.contains(it, ignoreCase = true) } -> tags += index
            else -> browse += index
        }
    }
    return buildList {
        if (ranking.isNotEmpty()) add(DiscoveryRailSection("榜单", ranking))
        if (channel.isNotEmpty()) add(DiscoveryRailSection("频道", channel))
        if (browse.isNotEmpty()) add(DiscoveryRailSection("浏览", browse))
        if (tags.isNotEmpty()) add(DiscoveryRailSection("标签", tags))
    }
}

internal fun discoveryTagTotal(filters: DiscoveryFilters): Int =
    filters.facets.sumOf { it.entries.size }

/**
 * Archive left filter rail: section captions, facet entries with counts,
 * layout switch and tag overview. Selection drives the same facet state as
 * the A^Z menu and the top capsules — one source of truth.
 */
@Composable
internal fun DiscoveryRail(
    filters: DiscoveryFilters,
    active: Int,
    enabled: Boolean,
    twoColumns: Boolean,
    gridAllowed: Boolean,
    onFacet: (Int) -> Unit,
    onLayout: (Boolean) -> Unit,
    onFullMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val sections = discoveryRailSections(filters)
    Column(
        modifier.width(88.dp).fillMaxHeight()
            .background(pageAppearanceColor(true, c.surface.copy(alpha = .72f)), RoundedCornerShape(18.dp))
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        sections.forEach { section ->
            Text(section.title, Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp),
                style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            section.facetIndices.forEach { index ->
                val facet = filters.facets[index]
                val selected = index == active
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (selected) c.primaryContainer.copy(alpha = .75f)
                            else c.surfaceVariant.copy(alpha = .35f))
                        .selectable(selected, enabled, Role.Tab) { onFacet(index) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                ) {
                    Text(facet.title, style = MaterialTheme.typography.labelLarge,
                        color = if (selected) c.onPrimaryContainer else c.onSurface,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${facet.entries.size} 项", style = MaterialTheme.typography.labelSmall,
                        color = c.onSurfaceVariant)
                }
            }
        }
        Text("布局", Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            IconToggleButton(checked = !twoColumns, onCheckedChange = { onLayout(false) }) {
                Icon(dev.yingzhou.app.ui.appGlyph("list"), "紧凑列表")
            }
            IconToggleButton(checked = twoColumns, enabled = gridAllowed || twoColumns,
                onCheckedChange = { onLayout(true) }) {
                Icon(dev.yingzhou.app.ui.appGlyph("grid"), "双列书卡")
            }
        }
        Text("标签总览 ${discoveryTagTotal(filters)}", Modifier.padding(start = 8.dp, top = 6.dp),
            style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
        TextButton(onClick = onFullMenu, modifier = Modifier.align(Alignment.Start)) {
            Text("全部分类", style = MaterialTheme.typography.labelLarge)
        }
    }
}
