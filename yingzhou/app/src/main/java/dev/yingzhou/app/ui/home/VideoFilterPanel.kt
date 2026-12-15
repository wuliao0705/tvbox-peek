package dev.yingzhou.app.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.ui.appearance.pageAppearanceColor

/** A short, stable row and a complete two-column chooser. No secondary layout variants. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoFilterPanel(filters: List<VodFilter>, selected: Map<String, String>,
    pick: (String, String) -> Unit, reset: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var opened by remember(filters) { mutableStateOf<String?>(null) }
    val dimensions = remember(filters) { filters.filter { it.key.isNotBlank() }.distinctBy { it.key } }
    val d = LocalHomeLayout.current.detail
    val rowScroll = rememberScrollState()
    // Consume only unused inner drag/fling. Reaching a filter edge must not move the poster grid.
    val scrollBoundary = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                Offset(0f, available.y)
            override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                Velocity(0f, available.y)
        }
    }
    val density = LocalDensity.current
    val rowHeight = with(density) {
        maxOf(d.n("filterHeightDp"), 48f,
            (d.n("filterSp") * 1.35f).sp.toDp().value + 10f,
            (d.n("filterLabelSp") * 1.3f).sp.toDp().value)
    }
    val visibleHeight = filterViewportHeight(dimensions.size, rowHeight).dp
    val active = dimensions.firstOrNull { it.key == opened }
    if (dimensions.isEmpty()) return
    Surface(Modifier.fillMaxWidth(), color = pageAppearanceColor(true, c.surface),
        shape = RoundedCornerShape(10.dp), contentColor = c.onSurface) {
        Column(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) {
            Column(Modifier.fillMaxWidth().heightIn(max = visibleHeight)
                .nestedScroll(scrollBoundary).verticalScroll(rowScroll)) {
                dimensions.forEach { dimension ->
                    CompactFilterRow(dimension, selected[dimension.key].orEmpty(), rowHeight.dp,
                        onOpen = { opened = dimension.key }, onPick = { pick(dimension.key, it) })
                }
            }
        }
    }
    if (active != null) {
        var query by remember(active.key) { mutableStateOf("") }
        val options = remember(active) { filterEntries(active) }
        val shown = options.filter { query.isBlank() || it.name.contains(query, true) }
        ModalBottomSheet(onDismissRequest = { opened = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.87f).navigationBarsPadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(active.name.ifBlank { "选择条件" }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("共 ${options.size} 项", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    IconButton(onClick = { opened = null }) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭选择") }
                }
                if (selected.values.any { it.isNotEmpty() }) TextButton(onClick = reset, modifier = Modifier.heightIn(min = 48.dp)) { Text("重置全部筛选") }
                if (options.size > 18) OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    singleLine = true, placeholder = { Text("搜索${active.name}") })
                LazyVerticalGrid(GridCells.Fixed(2), Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shown, key = { it.value }) { option ->
                        FilterTile(option, selected[active.key].orEmpty() == option.value, Modifier.fillMaxWidth()) {
                            pick(active.key, option.value); opened = null
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactFilterRow(dimension: VodFilter, current: String, rowHeight: Dp, onOpen: () -> Unit, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val options = remember(dimension) { filterEntries(dimension) }
    val d = LocalHomeLayout.current.detail
    val style = MaterialTheme.typography.labelLarge.copy(fontSize=d.n("filterSp").sp,lineHeight=(d.n("filterSp")*1.35f).sp,fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val widths = remember(options, style, density, measurer) {
        options.map { option -> measurer.measure(AnnotatedString(option.name.ifBlank { "全部" }), style,
            softWrap = false, maxLines = 1).size.width.let { textWidth ->
                maxOf(textWidth + with(density) { 16.dp.roundToPx() }, with(density) { 48.dp.roundToPx() }) } }
    }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 48.dp) {
    Row(Modifier.fillMaxWidth().height(rowHeight), verticalAlignment = Alignment.CenterVertically) {
        Text(dimension.name.ifBlank { dimension.key }, Modifier.width(48.dp).heightIn(min = 48.dp)
            .wrapContentHeight(Alignment.CenterVertically)
            .selectable(false, role = Role.Button, onClick = onOpen), maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall.copy(fontSize=d.n("filterLabelSp").sp,lineHeight=(d.n("filterLabelSp")*1.3f).sp), color = c.onSurfaceVariant)
        BoxWithConstraints(Modifier.weight(1f)) {
            val rowWidth = constraints.maxWidth
            val fit = visibleFilterIndices(widths, rowWidth,
                options.indexOfFirst { it.value == current }, with(density) { 3.dp.roundToPx() })
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                fit.forEach { index ->
                    val option = options[index]
                    val selected = current == option.value
                    Surface(Modifier.width(with(density) { widths[index].coerceAtMost(rowWidth).toDp() }).heightIn(min = 48.dp)
                        .semantics { contentDescription = option.name.ifBlank { "全部" } }
                        .selectable(selected, role = Role.RadioButton, onClick = { onPick(option.value) }),
                        shape = RoundedCornerShape(d.n("filterRadiusDp").dp),
                        color = if (selected) c.primaryContainer else Color.Transparent,
                        contentColor = if (selected) c.onPrimaryContainer else c.onSurface) {
                        Box(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
                            Text(option.name.ifBlank { "全部" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = style, fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold
                                    else androidx.compose.ui.text.font.FontWeight.Medium)
                        }
                    }
                }
            }
        }
        // Separate targets for each row; the complete list always stays accessible.
        IconButton(onClick = onOpen, modifier = Modifier.size(48.dp)) {
            Icon(dev.yingzhou.app.ui.appGlyph("expand"), "选择全部${dimension.name}（${options.size}项）", Modifier.size(19.dp), tint = c.onSurface)
        }
    }
    }
}

private fun filterEntries(dimension: VodFilter): List<FilterOption> =
    (if (dimension.values.none { it.value.isEmpty() }) listOf(FilterOption("全部", "")) else emptyList()) +
        dimension.values.distinctBy { it.value }

@Composable
private fun FilterTile(option: FilterOption, selected: Boolean, modifier: Modifier, choose: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = choose, modifier = modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(8.dp),
        color = if (selected) c.primaryContainer else Color.Transparent,
        contentColor = if (selected) c.onPrimaryContainer else c.onSurface) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Text(option.name.ifBlank { "全部" }, style = MaterialTheme.typography.labelLarge)
        }
    }
}
