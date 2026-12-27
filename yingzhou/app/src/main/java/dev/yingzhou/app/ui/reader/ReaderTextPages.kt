package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.*
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlin.math.floor

/** One rendered paragraph segment of a page: [start]/[length] are display offsets. */
private data class SegmentLayout(val start: Int, val length: Int,
    val layout: TextLayoutResult?, val top: Int)

private data class MeasuredPage(val range: TextPage, val segments: List<SegmentLayout>)

/** Use complete measured visual lines; preserve whitespace and original UTF-16 offsets verbatim. */
private fun indented(text: String, indentSp: Float): AnnotatedString {
    if (indentSp <= 0f) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var start = 0
        while (start < text.length) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            if (end > start && !text[start].isWhitespace()) {
                addStyle(ParagraphStyle(textIndent = TextIndent(firstLine = indentSp.sp)), start, end)
            }
            start = end + 1
        }
    }
}

/**
 * [height] is the settled page height (viewport minus the folio row while shown).
 *
 * Root cause of the half-empty page (真机图一: 10 行止于「盟主：」, 只填 59%):
 * measuring the whole page with [indented] ParagraphStyle ranges makes Compose
 * separate each styled paragraph as if newlines surrounded it, so every LF
 * boundary gains ~2 phantom blank lines in the measured layout. Rendering is
 * paragraph-by-paragraph, where those phantom lines never paint. The old
 * correction formula only accounted for logical blank segments and spacers, so
 * the estimated height was inflated by 2 lines per boundary and pagination
 * stopped believing the page was full.
 *
 * Fix: a candidate's rendered height is measured exactly the way it renders —
 * sum of per-paragraph layouts plus spacers — and the correction iteration is
 * fed that exact height until it fills [height] (first page also carries the
 * chapter heading). Whole-page layout is now only a window to propose line
 * boundaries, never a height oracle.
 */
private suspend fun measurePages(text: String, width: Int, height: Int, style: TextStyle,
    measurer: TextMeasurer, linePx: Float, headingPx: Int, indentSp: Float = 0f,
    spacerPx: Int = 0): List<MeasuredPage> {
    fun measureWindow(start: Int, available: Int): Pair<TextPage, Float> {
        val maxLines = (floor(available / linePx).toInt() + 4).coerceAtLeast(2)
        var windowEnd = (start + 4096).coerceAtMost(text.length)
        var layout: TextLayoutResult
        while (true) {
            if (windowEnd < text.length && Character.isLowSurrogate(text[windowEnd])) windowEnd++
            layout = measurer.measure(indented(text.substring(start, windowEnd), indentSp), style = style,
                constraints = Constraints(maxWidth = width), maxLines = maxLines, overflow = TextOverflow.Clip)
            if (windowEnd == text.length || layout.didOverflowHeight || layout.getLineBottom(layout.lineCount - 1) > available) break
            windowEnd = (start + (windowEnd - start) * 2).coerceAtMost(text.length)
        }
        val lineEnds = IntArray(layout.lineCount) { layout.getLineEnd(it, visibleEnd = false) }
        val lineBottoms = FloatArray(layout.lineCount) { layout.getLineBottom(it) }
        val line = TextPagination.measuredLine(lineBottoms, available)
        return TextPagination.page(text, start, start + lineEnds[line]) to lineBottoms[line]
    }
    // Paragraph heights are exact-render measurements; cache by absolute source
    // range so correction iterations only re-measure the partial head/tail segment.
    val segmentHeights = HashMap<Long, Int>()
    fun segmentHeight(absStart: Int, segment: String): Int {
        val key = (absStart.toLong() shl 32) or (absStart + segment.length).toLong()
        return segmentHeights.getOrPut(key) {
            measurer.measure(indented(segment, indentSp), style = style,
                constraints = Constraints(maxWidth = width), overflow = TextOverflow.Clip).size.height
        }
    }
    /** Exact rendered body height of [candidate], mirroring the render Column 1:1. */
    fun renderedBodyPx(candidate: TextPage): Int {
        val segments = TextPagination.displayText(text, candidate).split('\n')
        var total = 0
        var offset = 0
        segments.forEachIndexed { i, segment ->
            if (segment.isNotBlank()) total += segmentHeight(candidate.start + offset, segment)
            if (i < segments.lastIndex) total += spacerPx
            offset += segment.length + 1
        }
        return total
    }
    fun segmentLayouts(range: TextPage): List<SegmentLayout> {
        val segments = TextPagination.displayText(text, range).split('\n')
        val layouts = ArrayList<SegmentLayout>(segments.size)
        var top = 0
        var offset = 0
        segments.forEachIndexed { i, segment ->
            val layout = if (segment.isBlank()) null else measurer.measure(
                indented(segment, indentSp), style = style,
                constraints = Constraints(maxWidth = width), overflow = TextOverflow.Clip)
            layouts += SegmentLayout(offset, segment.length, layout, top)
            top += (layout?.size?.height ?: 0) + if (i < segments.lastIndex) spacerPx else 0
            offset += segment.length + 1
        }
        return layouts
    }
    val result = ArrayList<MeasuredPage>()
    var start = 0
    while (start < text.length) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        // Header is outside the chapter string. Only the first page has less room.
        val heading = if (start == 0) headingPx else 0
        val budget = (height - heading).coerceAtLeast(1)
        var available = budget
        var lo: Int? = null
        var hi: Int? = null
        var previousEnd = -1
        val candidates = ArrayList<TextPagination.MeasuredCandidate>()
        while (true) {
            val (candidate, _) = measureWindow(start, available)
            val bodyPx = renderedBodyPx(candidate)
            candidates += TextPagination.MeasuredCandidate(candidate, heading + bodyPx)
            // chooseCandidate below keeps the fullest fitting iterate. The budget
            // step is secant+bracket (see TextPagination.nextBudgetPx): stepping
            // by the raw deficit oscillates to a one-line page when indent=0 and
            // paragraph spacing >= line spacing (rendered >= 2x layout), and a
            // repeated candidate must not stop the iteration while it still
            // overflows or underfills by more than a line.
            if (candidate.end >= text.length || candidates.size >= 16) break
            if (bodyPx <= budget) lo = maxOf(lo ?: available, available)
            else hi = minOf(hi ?: available, available)
            val next = TextPagination.nextBudgetPx(available, bodyPx, budget, lo, hi,
                linePx, candidate.end == previousEnd) ?: break
            previousEnd = candidate.end
            if (next == available) break
            available = next
        }
        val range = TextPagination.chooseCandidate(candidates, height)
        result += MeasuredPage(range, segmentLayouts(range))
        start = range.end
        // Leave composition responsive for unusually large chapters. Cancellation is never swallowed.
        yield()
    }
    val visibleRanges = TextPagination.visiblePages(text, result.map { it.range }).toHashSet()
    return result.filter { it.range in visibleRanges }
}

@Composable
internal fun ReaderTextPages(item: PlaybackItem, document: ResolvedDocument.Text,
    settings: ReaderProgressStore.Settings, store: ReaderProgressStore,
    ui: ReaderUiPreferences, paged: Boolean, entryAtEnd: Boolean = false,
    zones: List<InkAction>, onAction: (InkAction) -> Unit, auto: Boolean, speed: Int, onStop: () -> Unit,
    onPreviousChapter: () -> Unit, onNextChapter: () -> Unit,
    onProgress: (Int, Int, Float) -> Unit, seekFraction: Float? = null,
    onSeekHandled: () -> Unit = {}, onOffset: (Int) -> Unit = {},
    pageJump: Int = 0, onPageJumpHandled: () -> Unit = {}) {
    val text = document.content
    val title = document.title.ifBlank { item.episodeName.ifBlank { item.title } }
    val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: 0
    var anchor by remember(item.identity, text) {
        val initial = if (entryAtEnd) text.length else ui.textOffset(item)
            ?: TextPagination.legacyOffset(text, store.position(item).index)
        mutableIntStateOf(initial.coerceIn(0, text.length))
    }
    fun save(offset: Int) {
        ui.saveTextOffset(item, offset)
        store.save(item, ReaderProgressStore.Position(TextPagination.legacyIndex(text, offset), 0))
    }
    DisposableEffect(item.identity, text) { onDispose { save(anchor) } }
    // Observe line changes, not pixels. Coalesce writes during scrolling; dispose always flushes.
    LaunchedEffect(item.identity, text) {
        snapshotFlow { anchor }.collectLatest { delay(300); save(it) }
    }
    val color = MaterialTheme.colorScheme.onBackground
    val style = TextStyle(fontSize = settings.size.sp, lineHeight = (settings.size * settings.spacing).sp,
        letterSpacing = (settings.size * settings.letterSpacing).sp,
        fontWeight = FontWeight(settings.fontWeight),
        fontFamily = if (settings.serif) FontFamily.Serif else FontFamily.SansSerif,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    val previous by rememberUpdatedState(onPreviousChapter)
    val next by rememberUpdatedState(onNextChapter)
    val stop by rememberUpdatedState(onStop)
    val progress by rememberUpdatedState(onProgress)
    val dark = InkReaderRules.night(settings.theme)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Pagination height is this reader's own settled viewport, never a shared or
        // cached height from another screen. Insets dispatch can report two heights in
        // quick succession (before/after status+navigation bars); debounce so that
        // flip does not thrash pagination, then repaginate once at the settled size.
        var settled by remember { mutableStateOf<androidx.compose.ui.unit.IntSize?>(null) }
        LaunchedEffect(constraints.maxWidth, constraints.maxHeight) {
            val candidate = androidx.compose.ui.unit.IntSize(constraints.maxWidth, constraints.maxHeight)
            if (settled == null) settled = candidate
            else { delay(120); settled = candidate }
        }
        val viewport = settled ?: androidx.compose.ui.unit.IntSize(constraints.maxWidth, constraints.maxHeight)
        val viewportWidthDp = with(density) { viewport.width.toDp() }
        val margin = TextPagination.marginDp(viewportWidthDp.value, viewport.width > viewport.height, settings.marginDp.toFloat()).dp
        val width = (viewport.width - with(density) { margin.roundToPx() } * 2).coerceAtLeast(1)
        // Reserve the 34dp folio row only while it is rendered below the pager/list.
        val height = TextPagination.pageTextBudgetPx(viewport.height,
            with(density) { TextPagination.FOLIO_DP.dp.roundToPx() }, settings.infoVisible, 0, 0)
        val linePx = with(density) { (settings.size * settings.spacing).sp.toPx() }
        val headingPx = with(density) {
            // Archive 式紧凑章名：标题只占一小条，正文从第一页就上下填满，
            // 不再用 192dp 装饰标题把首屏挤成半屏空白。
            val share = if (viewport.width > viewport.height) .08f else .10f
            minOf(64.dp.roundToPx(), (height * share).toInt(), (height - linePx).toInt())
                .coerceAtLeast(0).takeIf { it >= 40.dp.roundToPx() } ?: 0
        }
        val heading = with(density) { headingPx.toDp() }
        // Keep the previous pages on screen while remeasuring (insets settle, rotation,
        // typesetting change) instead of blanking to a spinner; the swap below re-anchors
        // by source offset, so the reading position survives every reflow.
        var measured by remember(text) { mutableStateOf<List<MeasuredPage>?>(null) }
        LaunchedEffect(text, width, height, style, density, headingPx, settings.indent, settings.paragraphSpacing) {
            val spacerPx = with(density) {
                (settings.paragraphSpacing * settings.size).dp.roundToPx() }
            measured = measurePages(text, width, height, style, measurer, linePx, headingPx,
                indentSp = settings.size * settings.indent, spacerPx = spacerPx)
        }
        val currentPages = measured
        if (currentPages == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                dev.yingzhou.app.ui.YzLoadingSpinner()
            }
        } else if (currentPages.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
                ReaderEmptyState("本章暂无正文", "书源没有返回可显示的内容，可换源或刷新本章。")
            }
        } else key(currentPages, paged) {
            val measured = currentPages
            val ranges = remember { measured.map { it.range } }
            val initialPage = remember { TextPagination.pageAt(ranges, anchor) }
            fun lineOffset(index: Int, offset: Int): Int {
                val rel = (offset - ranges[index].start).coerceAtLeast(0)
                val segment = measured[index].segments.lastOrNull { rel >= it.start }
                    ?: measured[index].segments.first()
                val layout = segment.layout
                val y = if (layout == null) segment.top else segment.top +
                    layout.getLineTop(layout.getLineForOffset(
                        (rel - segment.start).coerceIn(0, layout.layoutInput.text.length)))
                        .toInt().coerceAtLeast(0)
                return (if (index == 0) headingPx else 0) + y
            }
            val pager = rememberPagerState(initialPage = initialPage, pageCount = { measured.size })
            val list = rememberLazyListState(initialPage, remember { lineOffset(initialPage, anchor) })
            val scope = rememberCoroutineScope()
            val pageIndex = (if (paged) pager.currentPage else list.firstVisibleItemIndex).coerceIn(measured.indices)
            val move: (Int) -> Unit = { delta ->
                val target = pageIndex + delta
                when {
                    !paged && (if (delta < 0) list.canScrollBackward else list.canScrollForward) ->
                        scope.launch { list.animateScrollBy(delta * maxOf(linePx, height - linePx)) }
                    !paged && delta < 0 -> previous()
                    !paged -> next()
                    target < 0 -> previous()
                    target > measured.lastIndex -> next()
                    else -> scope.launch {
                        if (settings.mode == ReaderPageMode.NONE) pager.scrollToPage(target)
                        else pager.animateScrollToPage(target, animationSpec = tween(settings.speed.millis))
                    }
                }
            }
            val tap by rememberUpdatedState<(Int) -> Unit> { zone ->
                if (auto) stop() else when (val action = zones[zone]) {
                    InkAction.PREV -> move(-1)
                    InkAction.NEXT -> move(1)
                    else -> onAction(action)
                }
            }
            LaunchedEffect(paged) {
                // A reflow alone does not move the saved anchor back to the start of its page.
                var first = true
                snapshotFlow {
                    if (paged) pager.currentPage.coerceIn(measured.indices) to 0
                    else list.firstVisibleItemIndex.coerceIn(measured.indices) to list.firstVisibleItemScrollOffset
                }.distinctUntilChanged().collect { (index, scroll) ->
                    val page = measured[index]
                    if (!first && paged) anchor = page.range.start
                    if (!first && !paged) {
                        val y = (scroll - if (index == 0) headingPx else 0).coerceAtLeast(0)
                        val segment = page.segments.lastOrNull { it.layout != null && y >= it.top }
                            ?: page.segments.firstOrNull { it.layout != null }
                        anchor = segment?.layout?.let { layout ->
                            val line = layout.getLineForVerticalPosition(
                                (y - segment.top).coerceAtLeast(0).toFloat())
                            (page.range.start + segment.start + layout.getLineStart(line))
                                .coerceIn(page.range.start, page.range.end)
                        } ?: page.range.start
                    }
                    first = false
                    onOffset(anchor)
                }
            }
            // 音量键翻页：直接跳到目标页（1 起），左右翻页与上下滚动同口径。
            LaunchedEffect(pageJump) {
                if (pageJump > 0) {
                    val index = (pageJump - 1).coerceIn(0, measured.lastIndex.coerceAtLeast(0))
                    if (paged) pager.scrollToPage(index) else list.scrollToItem(index)
                    anchor = ranges.getOrNull(index)?.start ?: anchor
                    onPageJumpHandled()
                }
            }
            LaunchedEffect(seekFraction) {
                seekFraction?.let { fraction ->
                    val offset = (fraction * text.length).toInt().coerceIn(0, text.length)
                    val index = TextPagination.pageAt(ranges, offset)
                    if (paged) pager.scrollToPage(index) else list.scrollToItem(index, lineOffset(index, offset))
                    anchor = offset
                    onSeekHandled()
                }
            }
            val end = if (paged) pageIndex == measured.lastIndex else !list.canScrollForward && list.layoutInfo.totalItemsCount > 0
            // A short last page shares the viewport with its predecessor in vertical mode.
            val displayPage = if (end) measured.size else pageIndex + 1
            val fraction = if (end) 1f else anchor.toFloat() / text.length
            LaunchedEffect(displayPage, fraction) { progress(displayPage, measured.size, fraction) }
            LaunchedEffect(auto, speed) {
                if (auto && !paged) {
                    val px = with(density) { speed.dp.toPx() }
                    var last = withFrameNanos { it }
                    while (true) {
                        val now = withFrameNanos { it }
                        if (!list.canScrollForward) { stop(); break }
                        if (!list.isScrollInProgress) list.scrollBy(px * (now - last).coerceIn(0L, 80_000_000L) / 1e9f)
                        last = now
                    }
                }
            }
            val render: @Composable (Int) -> Unit = { index ->
                if (index == 0 && headingPx > 0) InkChapterHeading(title, heading, dark)
                val body = TextPagination.displayText(text, ranges[index])
                val paragraphs = remember(body) { body.split('\n') }
                Column(Modifier.fillMaxWidth()) {
                    paragraphs.forEachIndexed { i, paragraph ->
                        if (paragraph.isNotBlank()) BasicText(
                            indented(paragraph, settings.size * settings.indent),
                            style = style.copy(color = color), modifier = Modifier.fillMaxWidth(),
                            overflow = TextOverflow.Clip)
                        if (i < paragraphs.lastIndex) Spacer(Modifier.height(
                            (settings.paragraphSpacing * settings.size).dp))
                    }
                }
            }
            Column(Modifier.fillMaxSize().inkTaps(paged) { tap(it) }) {
                if (paged) HorizontalPager(pager, beyondViewportPageCount = 1,
                    modifier = Modifier.weight(1f).fillMaxWidth().readerEdgeSwipe(pager,
                        atStart = { pager.currentPage == 0 }, atEnd = { pager.currentPage == measured.lastIndex },
                        previous = { previous() }, next = { next() })) { index ->
                    val offset = pager.getOffsetDistanceInPages(index)
                    Column(Modifier.fillMaxSize().padding(horizontal = margin)
                        .graphicsLayer {
                            when (settings.mode) {
                                ReaderPageMode.COVER -> { translationX = offset * size.width * 0.92f; shadowElevation = 12f }
                                ReaderPageMode.SIMULATE -> {
                                    rotationY = offset * -28f; cameraDistance = 18f * density.density
                                    alpha = 1f - kotlin.math.abs(offset) * 0.25f
                                }
                                ReaderPageMode.MICRO -> { alpha = 1f - kotlin.math.abs(offset) * 0.55f
                                    scaleX = 1f - kotlin.math.abs(offset) * 0.04f
                                    scaleY = 1f - kotlin.math.abs(offset) * 0.04f }
                                else -> Unit
                            }
                        }) { render(index) }
                    // 分页已按实测行高填满本页：页内再套竖滚会与左右翻页/点按区
                    // 抢手势，还能把正文滚出半屏空白，故分页模式不内滚。
                } else LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = margin)) {
                    itemsIndexed(measured, key = { _, page -> page.range.start }) { index, _ -> render(index) }
                    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = onPreviousChapter, enabled = item.episodeIndex > 0,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text("上一章") }
                        TextButton(onClick = onNextChapter, enabled = item.episodeIndex + 1 < count,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text("下一章") }
                    } }
                }
                if (settings.infoVisible) InkFolio(displayPage, measured.size,
                    InkReaderRules.bookProgress(item.episodeIndex, count, fraction), document.incomplete, auto)
            }
        }
    }
}
