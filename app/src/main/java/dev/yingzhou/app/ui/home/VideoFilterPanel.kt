package dev.yingzhou.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.VodFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private val FilterOption.homeDisplayName: String
    get() = name.trim().ifBlank { value.trim().ifBlank { "全部" } }

private fun homeFilterOptionKey(value: String): String =
    "filter-option:${value.length}:$value"

/**
 * 二级分类筛选面板：布局由主题决定（CategoryDisplayRules.filterLayout）——
 * rows=维度行横滑（默认，行尾 v 开完整选择弹层）；wrap=每维展开平铺
 * 全部选项；grid=等宽网格（每行主题 filterColumns 个）。配色/字号/
 * 圆角/间距走主题 detail 的 filter* 字段，未设置时与旧版逐字一致
 * （短剧/阅读共用本面板，默认 spec 不受影响）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VideoFilterPanel(filters: List<VodFilter>, selected: Map<String, String>,
    pick: (String, String) -> Unit, reset: () -> Unit, layout: String = "rows") {
    val c = MaterialTheme.colorScheme
    var opened by remember(filters) { mutableStateOf<String?>(null) }
    val dimensions = remember(filters) { filters.filter { it.key.isNotBlank() }.distinctBy { it.key } }
    val d = LocalHomeLayout.current.detail
    val dimensionKeys = remember(dimensions) { dimensions.map { it.key } }
    val rowScroll = key(dimensionKeys) { rememberScrollState() }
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
    // 预览对齐：胶囊高约30、行距7、维度名34；不再48高行+56维度名。
    val rowHeight = with(density) {
        maxOf(d.n("filterHeightDp"), 37f,
            (d.n("filterSp").coerceIn(12f, 13.5f) * 1.35f).sp.toDp().value + 10f,
            (d.n("filterLabelSp").coerceIn(11f, 12.5f) * 1.3f).sp.toDp().value + 8f)
    }
    val visibleHeight = (filterViewportHeight(dimensions.size, rowHeight) +
        (minOf(dimensions.size, 3) - 1).coerceAtLeast(0) * 7f).dp
    val active = dimensions.firstOrNull { it.key == opened }
    if (dimensions.isEmpty()) return
    Surface(Modifier.fillMaxWidth(), color = Color.Transparent, contentColor = c.onSurface) {
        Column {
            // 功能设计升级（37H）：已选条件汇总 + 一键重置放在面板顶部，
            // 不必先展开某一维才知道筛了什么、才找得到重置（弹层内重复重置已删）。
            val activeSelections = dimensions.mapNotNull { dimension ->
                val value = selected[dimension.key].orEmpty()
                if (value.isEmpty()) null else {
                    val name = filterEntries(dimension).firstOrNull { it.value == value }
                        ?.homeDisplayName ?: value
                    "${dimension.name.trim().ifBlank { dimension.key }}：$name"
                }
            }
            if (activeSelections.isNotEmpty()) Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("已选 ${activeSelections.size} 项 · " + activeSelections.joinToString(" · "),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                    color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = reset, modifier = Modifier.heightIn(min = 36.dp)) {
                    Text("重置全部")
                }
            }
            if (layout == "wrap" || layout == "grid") {
                // 展开布局全部选项上屏，不再需要 v 弹层；与行式同一
                // 口径封顶三行高、区内下滑，展开区小而清晰，不把片目
                // 网格整屏推走（2026-12-26 哥哥定最多三个二级分类）。
                Column(Modifier.fillMaxWidth()
                    .heightIn(max = visibleHeight)
                    .filterViewportEdgeFade(rowScroll)
                    .nestedScroll(scrollBoundary).verticalScroll(rowScroll),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    dimensions.forEach { dimension ->
                        key(dimension.key) {
                            val current = selected[dimension.key].orEmpty()
                            ExpandedFilterDimension(
                                dimension, current,
                                grid = layout == "grid",
                                columns = CategoryDisplayRules
                                    .filterColumns(LocalHomeLayout.current),
                                onPick = {
                                    if (it != current) pick(dimension.key, it)
                                })
                        }
                    }
                }
            } else Column(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 4.dp).heightIn(max = visibleHeight + 11.dp)
                // 最多同时露三个维度行，更多维度在本区内下滑；底部
                // 渐隐提示下面还有，不额外占高把展开区撑大。
                .filterViewportEdgeFade(rowScroll)
                .nestedScroll(scrollBoundary).verticalScroll(rowScroll),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                dimensions.forEach { dimension ->
                    key(dimension.key) {
                        val current = selected[dimension.key].orEmpty()
                        CompactFilterRow(dimension, current, rowHeight.dp,
                            onOpen = { opened = dimension.key },
                            onPick = {
                                if (it != current) pick(dimension.key, it)
                            })
                    }
                }
            }
        }
    }
    if (active != null) {
        var query by remember(active.key) { mutableStateOf("") }
        val options = remember(active) { filterEntries(active) }
        val dimensionName = active.name.trim().ifBlank { active.key }
        val current = selected[active.key].orEmpty()
        val term = query.trim()
        val shown = remember(options, term) {
            if (term.isBlank()) {
                options
            } else {
                options.filter { option ->
                    option.homeDisplayName.contains(term, ignoreCase = true)
                }
            }
        }
        val currentIndex = remember(shown, current) {
            shown.indexOfFirst { it.value == current }.coerceAtLeast(0)
        }
        // 横屏多列（内页统一规则），不再写死两列把选项拉宽。
        val sheetColumns = dev.yingzhou.app.ui.medialist.InnerPageRules
            .sheetColumns(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp)
        val initialIndex = if (term.isEmpty()) {
            (currentIndex / sheetColumns * sheetColumns - sheetColumns).coerceAtLeast(0)
        } else {
            0
        }
        val resultGrid = key(active.key, term) {
            rememberLazyGridState(initialFirstVisibleItemIndex = initialIndex)
        }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = { opened = null }, shape = dev.yingzhou.app.ui.YzShape.prowSheet, sheetState = sheetState) {
            val focusManager = LocalFocusManager.current
            // 横屏内容收进最大宽居中，不整宽拉伸。
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = dev.yingzhou.app.ui.medialist.InnerPageRules.SHEET_MAX_WIDTH_DP.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(.87f)
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // 弹层页头与站源/接口选择同一层级（titleLarge 20sp 加粗）。
                    Text(active.name.ifBlank { "选择条件" }, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Text("共 ${options.size} 项", style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                    IconButton(
                        onClick = {
                            focusManager.clearFocus()
                            opened = null
                        },
                        modifier = Modifier.size(48.dp),
                    ) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭选择") }
                }
                Text("当前选择：" + (options.firstOrNull { it.value == current }
                        ?.homeDisplayName ?: current.ifBlank { "全部" }) +
                    if (selected.values.count { it.isNotEmpty() } > 1)
                        " · 共已选 ${selected.values.count { it.isNotEmpty() }} 项，重置在筛选面板顶部" else "",
                    style = MaterialTheme.typography.bodySmall, color = c.primary,
                    modifier = Modifier.padding(bottom = 4.dp))
                if (options.size > 18) OutlinedTextField(
                    query,
                    { query = it.take(100) },
                    Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "搜索$dimensionName",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    leadingIcon = {
                        dev.yingzhou.app.ui.SvgIcon("search", null)
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { query = "" },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    dev.yingzhou.app.ui.appGlyph("close"),
                                    contentDescription = "清空筛选关键词",
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() },
                    ),
                )
                if (term.isNotBlank() && shown.isNotEmpty()) {
                    Text(
                        "匹配 ${shown.size} 项",
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        color = c.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                LazyVerticalGrid(GridCells.Fixed(sheetColumns), Modifier.weight(1f),
                    state = resultGrid,
                    contentPadding = PaddingValues(top = 12.dp, bottom = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (shown.isEmpty()) {
                        item(
                            key = "filter:empty-result",
                            span = { GridItemSpan(maxLineSpan) },
                            contentType = "filter-empty",
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "没有匹配的筛选项",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "换个关键词，或清空后查看全部条件。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.onSurfaceVariant,
                                )
                                TextButton(
                                    onClick = {
                                        query = ""
                                        focusManager.clearFocus()
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text("清空关键词")
                                }
                            }
                        }
                    }
                    items(
                        shown,
                        key = { homeFilterOptionKey(it.value) },
                        contentType = { "filter-tile" },
                    ) { option ->
                        FilterTile(
                            option,
                            current == option.value,
                            Modifier.fillMaxWidth(),
                            dimensionName = dimensionName,
                        ) {
                            focusManager.clearFocus()
                            if (current != option.value) {
                                pick(active.key, option.value)
                            }
                            opened = null
                        }
                    }
                }
            }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompactFilterRow(dimension: VodFilter, current: String, rowHeight: Dp, onOpen: () -> Unit, onPick: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    val options = remember(dimension) { filterEntries(dimension) }
    val d = LocalHomeLayout.current.detail
    val dimensionName = dimension.name.trim().ifBlank { dimension.key }
    val style = MaterialTheme.typography.labelLarge.copy(fontSize=d.n("filterSp").coerceIn(12f, 13.5f).sp,lineHeight=(d.n("filterSp")*1.35f).sp,fontWeight = androidx.compose.ui.text.font.FontWeight.Normal)
    val selectedStyle = remember(style) { style.copy(fontWeight = FontWeight.Bold) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val currentIndex = remember(options, current) {
        options.indexOfFirst { it.value == current }
    }
    val currentName = options.getOrNull(currentIndex)?.homeDisplayName
        ?: current.ifBlank { "全部" }
    // Measured once per option set so LazyRow items keep stable widths while
    // scrolling (no reflow/jump when chips enter or leave the viewport).
    val widths = remember(options, selectedStyle, density, measurer) {
        val horizontalPadding = with(density) { 24.dp.roundToPx() }
        val minimumWidth = with(density) { 44.dp.roundToPx() }
        val maximumWidth = with(density) { 220.dp.roundToPx() }
        options.map { option ->
            val textWidth = measurer.measure(
                AnnotatedString(option.homeDisplayName.take(80)),
                selectedStyle,
                softWrap = false,
                maxLines = 1,
            ).size.width
            (textWidth + horizontalPadding).coerceIn(minimumWidth, maximumWidth)
        }
    }
    // Every option lives in the row now: swipe sideways past 爱情 to reach
    // 家庭/家族/萌宝… and tap directly; the v sheet stays for all/search.
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = filterRowInitialIndex(currentIndex, options.size),
    )
    // Selection changed outside the row (v sheet pick, reset, source reload):
    // bring the selected chip into view. Taps on already-visible chips and
    // manual swipes do not trigger this (keyed on the selection only).
    // Keyed on the option content too: a source reload that swaps labels or
    // widths at the same length/index must re-check the selection position.
    LaunchedEffect(currentIndex, options) {
        if (currentIndex !in options.indices) return@LaunchedEffect
        // Wait for the row to lay out the current options instead of giving
        // up on a not-yet-measured (or stale) layout.
        val info = withTimeoutOrNull(2_000) {
            snapshotFlow { listState.layoutInfo }
                .first { it.totalItemsCount == options.size }
        } ?: return@LaunchedEffect
        val item = info.visibleItemsInfo.firstOrNull { it.index == currentIndex }
        val needsScroll = item == null || filterItemNeedsScroll(
            item.offset, item.size, info.viewportStartOffset, info.viewportEndOffset,
        )
        if (needsScroll) listState.animateScrollToItem(
            currentIndex,
            scrollOffset = filterRowScrollOffsetPx(
                itemWidthPx = widths[currentIndex],
                viewportWidthPx = info.viewportEndOffset - info.viewportStartOffset,
                contextPx = with(density) { 56.dp.roundToPx() },
            ),
        )
    }
    val touchHeight = maxOf(rowHeight, 37.dp)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 37.dp) {
    Row(Modifier.fillMaxWidth().height(touchHeight), verticalAlignment = Alignment.CenterVertically) {
        // 去重复按键：展开入口只留行尾 v 键，维度名只作标签（无障碍读当前选择）。
        Text(dimensionName, Modifier.width(34.dp).heightIn(min = 37.dp)
            .semantics {
                contentDescription = "$dimensionName，当前选择$currentName"
            }
            .wrapContentHeight(Alignment.CenterVertically),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall.copy(fontSize=d.n("filterLabelSp").coerceIn(11f, 12.5f).sp,lineHeight=(d.n("filterLabelSp")*1.3f).sp,fontWeight=FontWeight.SemiBold), color = c.onSurface)
        LazyRow(
            state = listState,
            modifier = Modifier.weight(1f).height(touchHeight).filterRowEdgeFade(listState),
            // 胶囊间距默认6、封顶7（与卡距令牌同节奏，主题大间距不撑散）。
            horizontalArrangement = Arrangement.spacedBy(
                d.n("filterGapDp").coerceIn(4f, 7f).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(
                options,
                key = { _, option -> homeFilterOptionKey(option.value) },
                contentType = { _, _ -> "filter-option" },
            ) { index, option ->
                val selected = current == option.value
                val label = option.homeDisplayName
                // 二级分类恒胶囊（定稿小胶囊横滑）：主题圆角只调
                // 配色/字号，不把胶囊改回方块。
                val shape = RoundedCornerShape(50)
                // 主题二级配色：显式设置才覆盖，未设置选中金底、
                // 未选近不透明面板底（压氛围/壁纸保对比）。
                val previewGold = Color(0xFFF2C572)
                val pillFill = when {
                    selected && d.has("filterActiveFill") ->
                        d.tint("filterActiveFill", previewGold)
                    selected -> previewGold
                    // 未选底近不透明：旧 onSurface .07 透明胶囊压在
                    // 轮播氛围/壁纸上，字色对比全靠背景运气。
                    d.has("filterFill") -> d.tint("filterFill", c.surfaceContainerHigh)
                        .compositeOver(c.surface)
                    else -> c.surfaceContainerHigh.copy(alpha = .88f)
                }
                val pillInk = when {
                    selected && d.has("filterActiveInk") ->
                        d.tint("filterActiveInk", Color(0xFF241A0D)).legibleOn(pillFill)
                    selected -> Color(0xFF241A0D)
                    d.has("filterInk") ->
                        d.tint("filterInk", c.onSurface)
                    else -> c.onSurface
                }
                Surface(Modifier.width(with(density) { widths[index].toDp() }).height(touchHeight)
                    .clip(shape)
                    .semantics { contentDescription = "$dimensionName，$label" }
                    .selectable(
                        selected,
                        role = Role.RadioButton,
                        onClick = {
                            if (!selected) onPick(option.value)
                        },
                    ),
                    shape = shape,
                    color = Color.Transparent,
                    contentColor = pillInk) {
                    // Touch target stays the full row height (>=48dp); only the
                    // visible selected pill is tightened so it stops towering
                    // over the row like the old full-height white block.
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Box(
                            Modifier.heightIn(min = 30.dp)
                                .background(pillFill, shape)
                                .border(1.dp,
                                    if (selected) pillFill else d.tint("filterStroke", c.outlineVariant.copy(alpha = .55f)), shape)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = style, fontWeight = if (selected) FontWeight.Bold
                                    else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        // Separate targets for each row; the complete list always stays accessible.
        IconButton(onClick = onOpen, modifier = Modifier.size(36.dp)) {
            Icon(
                dev.yingzhou.app.ui.appGlyph("expand"),
                "选择全部${dimensionName}（${options.size}项），当前选择$currentName",
                Modifier.size(16.dp),
                tint = c.onSurfaceVariant,
            )
        }
    }
    }
}

/**
 * Alpha-fade whichever row edge still has options beyond it, hinting the row
 * swipes sideways. Same idea as the home toolbar scroll hint, but a real
 * alpha mask so it works over the page gradient instead of painting a band.
 * Scroll state is read in the draw phase only; swiping never recomposes.
 */
private fun Modifier.filterRowEdgeFade(state: LazyListState): Modifier =
    this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val band = 16.dp.toPx().coerceAtMost(size.width / 3f)
            if (band <= 0f || size.width <= 0f) return@drawWithContent
            val leftAlpha = if (state.canScrollBackward) 0f else 1f
            val rightAlpha = if (state.canScrollForward) 0f else 1f
            if (leftAlpha == 1f && rightAlpha == 1f) return@drawWithContent
            val edge = (band / size.width).coerceIn(0f, 0.5f)
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.Black.copy(alpha = leftAlpha),
                    edge to Color.Black,
                    (1f - edge) to Color.Black,
                    1f to Color.Black.copy(alpha = rightAlpha),
                ),
                blendMode = BlendMode.DstIn,
            )
        }

/**
 * Alpha-fade the bottom edge while more filter dimensions sit below the
 * three-row viewport (and the top edge once scrolled), hinting the area
 * scrolls internally. Scroll state is read in the draw phase only.
 */
private fun Modifier.filterViewportEdgeFade(state: ScrollState): Modifier =
    this.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val band = 18.dp.toPx().coerceAtMost(size.height / 4f)
            if (band <= 0f || size.height <= 0f) return@drawWithContent
            val topAlpha = if (state.canScrollBackward) 0f else 1f
            val bottomAlpha = if (state.canScrollForward) 0f else 1f
            if (topAlpha == 1f && bottomAlpha == 1f) return@drawWithContent
            val edge = (band / size.height).coerceIn(0f, 0.5f)
            drawRect(
                brush = Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = topAlpha),
                    edge to Color.Black,
                    (1f - edge) to Color.Black,
                    1f to Color.Black.copy(alpha = bottomAlpha),
                ),
                blendMode = BlendMode.DstIn,
            )
        }

private fun filterEntries(dimension: VodFilter): List<FilterOption> =
    (if (dimension.values.none { it.value.isEmpty() }) listOf(FilterOption("全部", "")) else emptyList()) +
        dimension.values.distinctBy { it.value }

@Composable
private fun FilterTile(
    option: FilterOption,
    selected: Boolean,
    modifier: Modifier,
    dimensionName: String,
    choose: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val label = option.homeDisplayName
    // 主题二级配色/圆角/字号：显式设置才覆盖弹层与网格共用此块，
    // 未设置与旧版一致（船头形+onSurface 实心选中）。
    val tileShape = if (d.has("filterRadiusDp"))
        RoundedCornerShape(dev.yingzhou.app.ui.medialist.PageDesignRules.radiusDp(d.n("filterRadiusDp")).dp)
    else dev.yingzhou.app.ui.YzShape.prowControl
    val tileFill = when {
        selected && d.has("filterActiveFill") -> d.tint("filterActiveFill", c.primary)
        selected -> c.primary
        d.has("filterFill") -> d.tint("filterFill", c.surfaceVariant.copy(alpha = .45f))
        else -> c.surfaceVariant.copy(alpha = .45f)
    }
    val tileInk = when {
        selected && d.has("filterActiveInk") ->
            d.tint("filterActiveInk", c.onPrimary).legibleOn(tileFill)
        selected -> c.onPrimary
        d.has("filterInk") -> d.tint("filterInk", c.onSurface)
        else -> c.onSurface
    }
    Surface(onClick = choose, modifier = modifier.heightIn(min = 48.dp)
        .then(if (d.has("filterStroke")) Modifier.border(
            1.dp, d.tint("filterStroke", c.outlineVariant), tileShape) else Modifier)
        .semantics {
            this.selected = selected
            contentDescription = "$dimensionName，$label"
        }, shape = tileShape,
        color = tileFill,
        contentColor = tileInk) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (selected) {
                    Text(
                        "✓",
                        modifier = Modifier.clearAndSetSemantics { },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    label,
                    modifier = Modifier.weight(1f, fill = false),
                    style = if (d.has("filterSp"))
                        MaterialTheme.typography.labelLarge.copy(
                            fontSize = d.n("filterSp").coerceIn(12f, 13.5f).sp,
                            lineHeight = (d.n("filterSp").coerceIn(12f, 13.5f) * 1.35f).sp)
                    else MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 展开式二级维度（wrap 平铺 / grid 等宽网格）：维度标题行（名+当前
 * 选择）下全部选项上屏，点选即筛，不再开弹层。字号/圆角/间距/
 * 配色全走主题 filter* 字段，与行式同一语言。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpandedFilterDimension(
    dimension: VodFilter,
    current: String,
    grid: Boolean,
    columns: Int,
    onPick: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val options = remember(dimension) { filterEntries(dimension) }
    val dimensionName = dimension.name.trim().ifBlank { dimension.key }
    val currentName = options.firstOrNull { it.value == current }?.homeDisplayName
        ?: current.ifBlank { "全部" }
    val gap = d.n("filterGapDp").dp
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(dimensionName,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = d.n("filterLabelSp").coerceIn(11f, 12.5f).sp,
                    lineHeight = (d.n("filterLabelSp").coerceIn(11f, 12.5f) * 1.3f).sp),
                fontWeight = FontWeight.SemiBold, color = c.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(" · $currentName",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = d.n("filterLabelSp").coerceIn(11f, 12.5f).sp),
                color = c.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            Text("${options.size} 项",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = d.n("filterLabelSp").coerceIn(11f, 12.5f).sp),
                color = c.onSurfaceVariant, maxLines = 1)
        }
        if (grid) {
            options.chunked(columns.coerceIn(2, 5)).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { option ->
                        FilterTile(
                            option, current == option.value,
                            Modifier.weight(1f), dimensionName = dimensionName,
                        ) { if (current != option.value) onPick(option.value) }
                    }
                    repeat(columns.coerceIn(2, 5) - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                options.forEach { option ->
                    key(homeFilterOptionKey(option.value)) {
                        FilterOptionChip(option, current == option.value, dimensionName) {
                            if (current != option.value) onPick(option.value)
                        }
                    }
                }
            }
        }
    }
}

/** 平铺选项胶囊：与预览行式同一金色圆胶囊。 */
@Composable
private fun FilterOptionChip(
    option: FilterOption,
    selected: Boolean,
    dimensionName: String,
    onPick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val d = LocalHomeLayout.current.detail
    val label = option.homeDisplayName
    val shape = if (d.n("filterRadiusDp") >= 24f) RoundedCornerShape(50) else RoundedCornerShape(dev.yingzhou.app.ui.medialist.PageDesignRules.radiusDp(d.n("filterRadiusDp")).dp)
    val fill = when {
        selected && d.has("filterActiveFill") -> d.tint("filterActiveFill", c.primary)
        selected -> Color(0xFFF2C572)
        d.has("filterFill") -> d.tint("filterFill", c.surfaceVariant.copy(alpha = .45f))
        else -> c.onSurface.copy(alpha = .07f)
    }
    val ink = when {
        selected && d.has("filterActiveInk") ->
            d.tint("filterActiveInk", c.onPrimary).legibleOn(fill)
        selected -> Color(0xFF241A0D)
        d.has("filterInk") -> d.tint("filterInk", c.onSurface)
        else -> c.onSurface
    }
    Box(
        Modifier.heightIn(min = 37.dp).clip(shape)
            .semantics {
                this.selected = selected
                contentDescription = "$dimensionName，$label"
            }
            .selectable(selected, role = Role.RadioButton, onClick = onPick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.heightIn(min = 30.dp).background(fill, shape)
                .border(1.dp, if (selected) fill else d.tint("filterStroke", c.outlineVariant.copy(alpha = .55f)), shape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                fontSize = d.n("filterSp").coerceIn(12f, 13.5f).sp,
                lineHeight = (d.n("filterSp").coerceIn(12f, 13.5f) * 1.35f).sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
