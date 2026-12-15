package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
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
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .combinedClickable(role = Role.Button, onClickLabel = "切换书源", onClick = pick,
            onLongClickLabel = if (hasMenu) "打开本源全部分类和筛选" else null,
            onLongClick = if (hasMenu) full else null), verticalAlignment = Alignment.CenterVertically) {
        Text(name ?: "选择发现书源", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(appGlyph("expand"), null, Modifier.size(19.dp))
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
            scrollState = scroll, shape = RoundedCornerShape(22.dp), containerColor = c.surfaceContainerHigh) {
            facets.forEachIndexed { i, facet ->
                val checked = i == active
                Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (checked) c.primaryContainer else Color.Transparent)
                    .selectable(checked, enabled, Role.RadioButton) { open = false; select(i) }
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(facet.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        color = if (checked) c.onPrimaryContainer else c.onSurface)
                    if (checked) RadioButton(true, null, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
internal fun SourceFilterStrip(filters: DiscoveryFilters, values: Map<String,String>, index: Int,
    active: String, enabled: Boolean, change: (DiscoverItem, String?) -> Unit) {
    if (filters.inline.isNotEmpty()) {
        LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filters.inline, key = { it.id }) { item ->
                Box(Modifier.widthIn(max = 285.dp)) {
                    DiscoverControl(item, values[item.title], enabled) { value -> change(item, value) }
                }
            }
        }
    }
    val facet = filters.facets.getOrNull(index) ?: return
    val tags = rememberLazyListState()
    LaunchedEffect(facet, active) {
        val target = facet.entries.indexOfFirst { it.id == active }.coerceAtLeast(0)
        if (tags.layoutInfo.visibleItemsInfo.none { it.index == target && it.offset >= 0 &&
                it.offset + it.size <= tags.layoutInfo.viewportEndOffset }) tags.scrollToItem(target)
    }
    val c = MaterialTheme.colorScheme
    LazyRow(Modifier.fillMaxWidth(), state = tags, contentPadding = PaddingValues(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(facet.entries, key = { it.id }) { item ->
            val selected = item.id == active
            Box(Modifier.heightIn(min = 48.dp).selectable(selected, enabled, Role.Tab) { change(item, null) },
                contentAlignment = Alignment.Center) {
                Text(item.label, Modifier.widthIn(max = 166.dp).clip(RoundedCornerShape(50))
                    .background(if (selected) c.primaryContainer.copy(alpha = .65f)
                        else c.surfaceVariant.copy(alpha = .6f))
                    .padding(vertical = 7.dp, horizontal = 13.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) c.onPrimaryContainer else c.onSurface)
            }
        }
    }
}
