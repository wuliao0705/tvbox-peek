package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.ui.appGlyph

@Composable
private fun AzSymbol() {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(25.dp).semantics { contentDescription = "A^Z 筛选器" }) {
        val u = size.minDimension / 24f
        val letters = Path().apply {
            moveTo(1.5f*u,17*u); lineTo(6*u,7*u); lineTo(10.5f*u,17*u)
            moveTo(3.2f*u,13.4f*u); lineTo(8.8f*u,13.4f*u)
            moveTo(13.6f*u,7.3f*u); lineTo(22*u,7.3f*u); lineTo(13.6f*u,16.8f*u); lineTo(22*u,16.8f*u)
        }
        drawPath(letters, ink, style = Stroke(width = 1.8f*u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        for (sign in listOf(-1, 1)) drawPath(Path().apply {
            moveTo(9.5f*u, (12 + sign*7.5f)*u); lineTo(12*u, (12 + sign*10)*u)
            lineTo(14.5f*u, (12 + sign*7.5f)*u); close()
        }, ink)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DiscoveryTitle(name: String?, hasMenu: Boolean, pick: () -> Unit, full: () -> Unit) {
    // Archive 顶部源下拉：胶囊底 + 源名 + 下拉箭头，一眼看出可点切换（旧版纯文字像标题）。
    Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f))
        .combinedClickable(role = Role.Button, onClickLabel = "切换书源", onClick = pick,
            onLongClickLabel = if (hasMenu) "打开本源全部分类和筛选" else null,
            onLongClick = if (hasMenu) full else null)
        .padding(start = 16.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name ?: "选择发现书源", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(appGlyph("expand"), "切换书源", Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun AzFilter(facets: List<DiscoveryFacet>, active: Int, enabled: Boolean, select: (Int) -> Unit) {
    var open by remember(facets) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val scroll = androidx.compose.foundation.rememberScrollState()
    val width = (LocalConfiguration.current.screenWidthDp * .55f).coerceIn(180f,320f)
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.semantics {
            stateDescription = facets.getOrNull(active)?.title.orEmpty()
        }) { AzSymbol() }
        DropdownMenu(open, { open = false }, modifier = Modifier.width(width.dp).heightIn(max = 396.dp),
            scrollState = scroll, shape = RoundedCornerShape(12.dp), containerColor = c.surfaceContainerHigh) {
            facets.forEachIndexed { i, facet ->
                val checked = i == active
                Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (checked) c.primary else Color.Transparent)
                    .selectable(checked, enabled, Role.RadioButton) { open = false; select(i) }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(facet.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = if (checked) c.onPrimary else c.onSurface)
                    if (checked) Text("✓", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = c.onPrimary)
                }
            }
        }
    }
}

/**
 * Archive discovery header, per the reference screenshot:
 * row 1 plain-text dropdowns — inline source selectors （频道： 男生）,
 * the facet selector （浏览： 榜单） and layout （布局： 紧凑）;
 * row 2 horizontally scrolling entry labels （推荐榜/完本榜/…),
 * selected one on a light pill, the rest plain text.
 */
@Composable
internal fun SourceFilterStrip(filters: DiscoveryFilters, values: Map<String,String>, index: Int,
    active: String, enabled: Boolean, change: (DiscoverItem, String?) -> Unit,
    twoColumns: Boolean = false, gridAllowed: Boolean = true,
    onLayout: (Boolean) -> Unit = {}, onFacet: (Int) -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        filters.inline.forEach { item ->
            Box(Modifier.widthIn(max = 220.dp)) {
                DiscoverControl(item, values[item.title], enabled) { value -> change(item, value) }
            }
        }
        if (filters.facets.isNotEmpty()) {
            var open by remember(filters) { mutableStateOf(false) }
            Box {
                Text("浏览: ${filters.facets.getOrNull(index)?.title.orEmpty()}",
                    Modifier.clip(RoundedCornerShape(8.dp))
                        .heightIn(min = 48.dp).selectable(false, enabled, Role.Button) { open = true }
                        .padding(vertical = 12.dp),
                    style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1)
                DropdownMenu(open, { open = false }) {
                    filters.facets.forEachIndexed { i, facet ->
                        DropdownMenuItem(text = { Text(readerChoiceLabel(facet.title, i == index)) },
                            onClick = { open = false; onFacet(i) })
                    }
                }
            }
        }
        var layoutOpen by remember { mutableStateOf(false) }
        Box {
            // 标签报实际显示：双列偏好被窄屏/大字体压住时显示紧凑，不报假双列。
            Text("布局: ${if (twoColumns && gridAllowed) "双列" else "紧凑"}",
                Modifier.clip(RoundedCornerShape(8.dp))
                    .heightIn(min = 48.dp).selectable(false, true, Role.Button) { layoutOpen = true }
                    .padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, color = c.onSurface, maxLines = 1)
            DropdownMenu(layoutOpen, { layoutOpen = false }) {
                DropdownMenuItem(text = { Text(readerChoiceLabel("紧凑", !(twoColumns && gridAllowed))) }, onClick = { layoutOpen = false; onLayout(false) })
                DropdownMenuItem(text = { Text(readerChoiceLabel("双列", twoColumns && gridAllowed)) }, enabled = gridAllowed,
                    onClick = { layoutOpen = false; onLayout(true) })
            }
        }
    }
    // remember/LaunchedEffect 不能放在条件 return 之后：facets 由空变非空时
    // 槽位错位，标签行滚动状态会串到别的组合上。
    val facet = filters.facets.getOrNull(index)
    val tags = rememberLazyListState()
    LaunchedEffect(facet, active) {
        val current = facet ?: return@LaunchedEffect
        val target = current.entries.indexOfFirst { it.id == active }.coerceAtLeast(0)
        if (tags.layoutInfo.visibleItemsInfo.none { it.index == target && it.offset >= 0 &&
                it.offset + it.size <= tags.layoutInfo.viewportEndOffset }) tags.scrollToItem(target)
    }
    if (facet == null) return
    LazyRow(Modifier.fillMaxWidth(), state = tags,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(facet.entries, key = { it.id }) { item ->
            val selected = item.id == active
            Box(Modifier.heightIn(min = 48.dp).selectable(selected, enabled, Role.Tab) { change(item, null) },
                contentAlignment = Alignment.Center) {
                Text(readerChoiceLabel(item.label, selected), Modifier.widthIn(max = 180.dp).clip(RoundedCornerShape(999.dp))
                    .background(if (selected) c.primary else Color.Transparent)
                    .padding(vertical = 8.dp, horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) c.onPrimary else c.onSurfaceVariant)
            }
        }
    }
}
