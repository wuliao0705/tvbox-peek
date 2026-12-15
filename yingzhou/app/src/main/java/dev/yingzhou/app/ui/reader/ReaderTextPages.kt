package dev.yingzhou.app.ui.reader

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.SpanStyle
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

private data class MeasuredPage(val range: TextPage, val layout: TextLayoutResult)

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

private suspend fun measurePages(text: String, width: Int, height: Int, style: TextStyle,
    measurer: TextMeasurer, maxLines: Int, headingPx: Int, indentSp: Float = 0f,
    paragraphReservePx: Int = 0): List<MeasuredPage> {
    val result = ArrayList<MeasuredPage>()
    var start = 0
    while (start < text.length) {
        // Header is outside the chapter string. Only the first page has less room.
        val available = (height - paragraphReservePx - if (start == 0) headingPx else 0).coerceAtLeast(1)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        var windowEnd = (start + 4096).coerceAtMost(text.length)
        var layout: TextLayoutResult
        while (true) {
            if (windowEnd < text.length && Character.isLowSurrogate(text[windowEnd])) windowEnd++
            layout = measurer.measure(indented(text.substring(start, windowEnd), indentSp), style = style,
                constraints = Constraints(maxWidth = width), maxLines = maxLines, overflow = TextOverflow.Clip)
            if (windowEnd == text.length || layout.didOverflowHeight || layout.getLineBottom(layout.lineCount - 1) > available) break
            windowEnd = (start + (windowEnd - start) * 2).coerceAtMost(text.length)
        }
        val range = TextPagination.measuredPage(text, start,
            IntArray(layout.lineCount) { layout.getLineEnd(it, visibleEnd = false) },
            FloatArray(layout.lineCount) { layout.getLineBottom(it) }, available)
        val exact = measurer.measure(indented(TextPagination.displayText(text, range), indentSp), style = style,
            constraints = Constraints(maxWidth = width), overflow = TextOverflow.Clip)
        result += MeasuredPage(range, exact)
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
    onSeekHandled: () -> Unit = {}, onOffset: (Int) -> Unit = {}) {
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
        val margin = (when { maxWidth < 340.dp -> 14.dp; maxWidth < 600.dp -> 22.dp; else -> maxOf(32.dp, (maxWidth - 670.dp) / 2) } + settings.marginDp.dp).coerceAtLeast(6.dp)
        val width = (constraints.maxWidth - with(density) { margin.roundToPx() } * 2).coerceAtLeast(1)
        val height = (constraints.maxHeight - with(density) { 34.dp.roundToPx() }).coerceAtLeast(1)
        val linePx = with(density) { (settings.size * settings.spacing).sp.toPx() }
        val headingPx = with(density) {
            minOf(192.dp.roundToPx(), (height * .32f).toInt(), (height - linePx).toInt())
                .coerceAtLeast(0).takeIf { it >= 46.dp.roundToPx() } ?: 0
        }
        val heading = with(density) { headingPx.toDp() }
        // Never feed synthetic whitespace, decoration or heading text into the pagination engine.
        val pages by key(text, width, height, style, density, headingPx, settings.indent, settings.paragraphSpacing) {
            produceState<List<MeasuredPage>?>(null) {
                val reserve = with(density) { (settings.paragraphSpacing * settings.size * 4).dp.roundToPx() }
                value = measurePages(text, width, height, style, measurer,
                    (floor(height / linePx).toInt() + 4).coerceAtLeast(2), headingPx,
                    indentSp = settings.size * settings.indent, paragraphReservePx = reserve)
            }
        }
        val measured = pages
        if (measured == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (measured.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("本章正文没有可显示的内容，请重试或更换章节")
            }
        } else key(measured, paged) {
            val ranges = remember { measured.map { it.range } }
            val initialPage = remember { TextPagination.pageAt(ranges, anchor) }
            fun lineOffset(index: Int, offset: Int): Int {
                val layout = measured[index].layout
                val line = layout.getLineForOffset((offset - ranges[index].start).coerceIn(0, layout.layoutInput.text.length))
                return (if (index == 0 && line > 0) headingPx else 0) + layout.getLineTop(line).toInt().coerceAtLeast(0)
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
                        val line = page.layout.getLineForVerticalPosition(y.toFloat())
                        anchor = (page.range.start + page.layout.getLineStart(line)).coerceIn(page.range.start, page.range.end)
                    }
                    first = false
                    onOffset(anchor)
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
                if (settings.paragraphSpacing <= 0f) {
                    BasicText(indented(body, settings.size * settings.indent), style = style.copy(color = color),
                        modifier = Modifier.fillMaxWidth(), overflow = TextOverflow.Clip)
                } else {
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
                        }
                        .verticalScroll(rememberScrollState())) { render(index) }
                } else LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = margin)) {
                    itemsIndexed(measured, key = { _, page -> page.range.start }) { index, _ -> render(index) }
                    item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = onPreviousChapter, enabled = item.episodeIndex > 0) { Text("上一章") }
                        TextButton(onClick = onNextChapter, enabled = item.episodeIndex + 1 < count) { Text("下一章") }
                    } }
                }
                if (settings.infoVisible) InkFolio(displayPage, measured.size,
                    InkReaderRules.bookProgress(item.episodeIndex, count, fraction), document.incomplete, auto)
            }
        }
    }
}
