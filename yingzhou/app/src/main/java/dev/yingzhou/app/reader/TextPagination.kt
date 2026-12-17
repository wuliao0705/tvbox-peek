package dev.yingzhou.app.reader

/** UTF-16 offsets into the untouched resolved chapter. Ranges are contiguous and end-exclusive. */
data class TextPage(val start: Int, val end: Int)

object TextPagination {
    /** 页脚行高（dp）：渲染 InkFolio 与分页预算共用同一常量，禁止两处各写一份。 */
    const val FOLIO_DP = 34

    /**
     * 正文左右边距（dp）唯一口径：纯文本分页/渲染与富文本 JS reflow 必须同源。
     * 竖屏大屏栏宽上限 670dp；横屏放宽到 960dp，避免横屏只占中间窄栏的半屏感。
     * [userMarginDp] 为用户附加边距。
     */
    fun marginDp(viewportWidthDp: Float, landscape: Boolean, userMarginDp: Float): Float {
        val cap = if (landscape) 960f else 670f
        val base = when {
            viewportWidthDp < 340f -> 14f
            viewportWidthDp < 600f -> 22f
            else -> maxOf(32f, (viewportWidthDp - cap) / 2f)
        }
        return (base + userMarginDp).coerceAtLeast(6f)
    }

    /**
     * A visibility check, not a sanitizer: source text and every UTF-16 offset stay unchanged.
     * Unicode whitespace, controls, format characters and unattached marks cannot paint as prose.
     */
    fun hasVisibleText(text: String): Boolean {
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            offset += Character.charCount(codePoint)
            when (Character.getType(codePoint)) {
                Character.CONTROL.toInt(), Character.FORMAT.toInt(),
                Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
                Character.ENCLOSING_MARK.toInt(), Character.SURROGATE.toInt(),
                Character.UNASSIGNED.toInt() -> continue
            }
            if (!Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)) return true
        }
        return false
    }

    /** Filter visually empty measured ranges while retaining original document offsets. */
    fun visiblePages(text: String, pages: List<TextPage>): List<TextPage> =
        pages.filter { hasVisibleText(displayText(text, it)) }

    /** The measuring caller supplies the end of the last complete visual line that fits. */
    fun page(text: String, start: Int, measuredEnd: Int): TextPage {
        require(start in 0 until text.length)
        var end = measuredEnd.coerceIn(start + 1, text.length)
        // Never bisect a surrogate pair even if a platform line breaker returns a bad boundary.
        if (end < text.length && Character.isLowSurrogate(text[end]) && Character.isHighSurrogate(text[end - 1])) end--
        if (end <= start) end = (start + Character.charCount(text.codePointAt(start))).coerceAtMost(text.length)
        return TextPage(start, end)
    }

    /** A layout ending in LF creates a phantom final line. The next page owns that line. */
    fun displayText(text: String, page: TextPage): String {
        val raw = text.substring(page.start, page.end)
        return if (page.end < text.length) raw.removeSuffix("\n") else raw
    }

    /** Last complete visual line whose bottom fits [height]; always at least line 0. */
    fun measuredLine(lineBottoms: FloatArray, height: Int): Int {
        require(lineBottoms.isNotEmpty())
        var line = 0
        while (line + 1 < lineBottoms.size && lineBottoms[line + 1] <= height) line++
        return line
    }

    /** Fitting lines come from the real text layout; never use character-count page sizes. */
    fun measuredPage(text: String, start: Int, lineEnds: IntArray, lineBottoms: FloatArray, height: Int): TextPage {
        require(lineEnds.isNotEmpty() && lineEnds.size == lineBottoms.size)
        return page(text, start, start + lineEnds[measuredLine(lineBottoms, height)])
    }

    /** One correction-iteration candidate and its estimated rendered height in px. */
    data class MeasuredCandidate(val range: TextPage, val renderedPx: Int)

    /**
     * The spacer/blank correction is discrete, so iterating it can oscillate around
     * the budget instead of converging; accepting the last iterate could overflow
     * the page (bottom lines pushed into in-page scroll) or underfill it (blank
     * lower half). Pick the fullest candidate that fits; if none fits, the least
     * overflowing one. All candidates share the same start offset.
     */
    fun chooseCandidate(candidates: List<MeasuredCandidate>, budgetPx: Int): TextPage {
        require(candidates.isNotEmpty())
        val fitting = candidates.filter { it.renderedPx <= budgetPx }
        return if (fitting.isNotEmpty())
            fitting.maxWith(compareBy({ it.renderedPx }, { it.range.end })).range
        else
            candidates.minWith(compareBy({ it.renderedPx }, { it.range.end })).range
    }

    /** Paragraph segments of one rendered page: split on LF exactly as the renderer does. */
    data class SegmentStats(val segments: Int, val blankSegments: Int)

    fun segmentStats(display: String): SegmentStats {
        if (display.isEmpty()) return SegmentStats(0, 0)
        var segments = 1
        var blank = 0
        var segmentBlank = true
        for (c in display) {
            if (c == '\n') {
                if (segmentBlank) blank++
                segments++
                segmentBlank = true
            } else if (!c.isWhitespace()) segmentBlank = false
        }
        if (segmentBlank) blank++
        return SegmentStats(segments, blank)
    }

    /**
     * Rendered height minus measured height for a page rendered paragraph-by-paragraph:
     * each LF boundary adds one paragraph spacer, while a blank segment that the text
     * layout measured as a full line paints nothing. Negative when blank lines dominate
     * (the old fixed reserve left the lower half of such pages empty); the caller feeds
     * this back into the measured budget until rendered height fills the page.
     */
    fun renderedCorrectionPx(display: String, lineHeightPx: Float, spacerPx: Int): Int {
        if (spacerPx <= 0) return 0
        val stats = segmentStats(display)
        if (stats.segments == 0) return 0
        val spacers = (stats.segments - 1) * spacerPx
        val collapsedBlanks = stats.blankSegments * lineHeightPx
        return kotlin.math.round(spacers - collapsedBlanks).toInt()
    }

    /**
     * Text height available on one page. The folio row is reserved only while it is
     * actually shown; the chapter heading only on the first page (caller passes 0
     * afterwards). [correctionPx] is [renderedCorrectionPx] of the candidate page.
     */
    fun pageTextBudgetPx(viewportPx: Int, folioPx: Int, infoVisible: Boolean,
        headingPx: Int, correctionPx: Int): Int =
        (viewportPx - (if (infoVisible) folioPx else 0) - headingPx - correctionPx)
            .coerceAtLeast(1)

    fun pageAt(pages: List<TextPage>, offset: Int): Int {
        if (pages.isEmpty()) return 0
        var low = 0
        var high = pages.lastIndex
        while (low < high) {
            val mid = (low + high + 1) ushr 1
            if (pages[mid].start <= offset) low = mid else high = mid - 1
        }
        // Empty ranges may have been omitted. Resume into a gap at the next readable page.
        if (low < pages.lastIndex && offset >= pages[low].end) return low + 1
        return low
    }

    fun legacyIndex(text: String, offset: Int): Int {
        var index = 0
        var start = 0
        val target = offset.coerceIn(0, text.length)
        while (start < target) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val chunks = ((end - start + 2047) / 2048).coerceAtLeast(1)
            if (target <= end) return index + ((target - start) / 2048).coerceAtMost(chunks - 1)
            index += chunks
            start = end + 1
        }
        return index
    }

    /** Matches the former paragraph/chunk representation solely for migrating existing progress. */
    fun legacyOffset(text: String, paragraphIndex: Int): Int {
        var index = 0
        var start = 0
        while (start < text.length) {
            val newline = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val length = newline - start
            val chunks = ((length + 2047) / 2048).coerceAtLeast(1)
            if (paragraphIndex < index + chunks) return (start + (paragraphIndex - index).coerceAtLeast(0) * 2048).coerceAtMost(newline)
            index += chunks
            start = newline + 1
        }
        return text.length
    }
}
