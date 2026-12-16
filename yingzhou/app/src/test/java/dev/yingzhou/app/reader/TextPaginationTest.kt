package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Offline regression samples for invisible-only runs and original-offset pagination. */
class TextPaginationTest {
    @Test fun visibleTextAndUnicodeOnlyWhitespaceAreDistinguished() {
        assertTrue(TextPagination.hasVisibleText("第一章 武道：天地有正气。"))
        assertTrue(TextPagination.hasVisibleText("\u200B\uFEFF正文\u200B"))
        assertFalse(TextPagination.hasVisibleText(" \t\r\n\u00A0\u3000\u200B\u2060\uFEFF\u200D"))
        assertFalse(TextPagination.hasVisibleText("\u0301\u20DD"))
    }

    @Test fun blankMeasuredRangesDoNotBecomePagesOrRenumberOffsets() {
        val source = "\u200B\u200B\n\u3000\n第一段\n\u00A0\u2060\n第二段\n"
        val candidates = listOf(
            TextPage(0, 3), TextPage(3, 5), TextPage(5, 9),
            TextPage(9, 12), TextPage(12, 16), TextPage(16, source.length)
        )
        val visible = TextPagination.visiblePages(source, candidates)
        assertEquals(listOf(TextPage(5, 9), TextPage(12, 16)), visible)
        assertEquals("第一段", TextPagination.displayText(source, visible[0]))
        assertEquals("第二段\n", TextPagination.displayText(source, visible[1]))
        assertEquals(1, TextPagination.pageAt(visible, 10))
        assertEquals(0, TextPagination.pageAt(visible, 8))
        assertEquals(12, visible[1].start) // source UTF-16 offset survives skipped blanks.
    }

    @Test fun renderedCorrectionAccountsBlankCollapseAndParagraphSpacers() {
        // Blank-line chapter: layout measured blank segments as full lines (36px) but
        // the renderer paints only spacers (10px) there, so rendered < measured and the
        // budget must grow (negative correction) or the lower half of the page is blank.
        val blankHeavy = "第一段\n\n第二段\n\n第三段"
        assertEquals(TextPagination.SegmentStats(5, 2), TextPagination.segmentStats(blankHeavy))
        assertEquals(4 * 10 - 2 * 36, TextPagination.renderedCorrectionPx(blankHeavy, 36f, 10))
        // Single-newline short paragraphs: spacers dominate, budget must shrink.
        val spacerHeavy = "甲\n乙\n丙\n丁"
        assertEquals(TextPagination.SegmentStats(4, 0), TextPagination.segmentStats(spacerHeavy))
        assertEquals(3 * 10, TextPagination.renderedCorrectionPx(spacerHeavy, 36f, 10))
        // No paragraph spacing: rendering is the measured layout verbatim.
        assertEquals(0, TextPagination.renderedCorrectionPx(blankHeavy, 36f, 0))
        assertEquals(TextPagination.SegmentStats(0, 0), TextPagination.segmentStats(""))
    }

    @Test fun pageBudgetReservesFolioOnlyWhileShownAndHeadingOnlyWhenPassed() {
        assertEquals(2000 - 102, TextPagination.pageTextBudgetPx(2000, 102, true, 0, 0))
        assertEquals(2000, TextPagination.pageTextBudgetPx(2000, 102, false, 0, 0))
        assertEquals(2000 - 102 - 500, TextPagination.pageTextBudgetPx(2000, 102, true, 500, 0))
        // Negative correction (blank-heavy page) enlarges the measured budget to fill.
        assertEquals(2000 - 102 + 32, TextPagination.pageTextBudgetPx(2000, 102, true, 0, -32))
    }

    @Test fun chooseCandidatePicksFullestFittingIterateWhenCorrectionOscillates() {
        fun cand(end: Int, rendered: Int) =
            TextPagination.MeasuredCandidate(TextPage(0, end), rendered)
        // Spacer-heavy: first iterate overflows, corrected one fits.
        assertEquals(TextPage(0, 80), TextPagination.chooseCandidate(
            listOf(cand(100, 2100), cand(80, 1950)), 2000))
        // Blank-heavy: first iterate underfills (blank lower half), enlarged fits fuller.
        assertEquals(TextPage(0, 140), TextPagination.chooseCandidate(
            listOf(cand(100, 1200), cand(140, 1980), cand(150, 2050)), 2000))
        // Nothing fits (single huge line): least overflow wins, progress is kept.
        assertEquals(TextPage(0, 10), TextPagination.chooseCandidate(
            listOf(cand(30, 2600), cand(10, 2200)), 2000))
        assertEquals(1, TextPagination.measuredLine(floatArrayOf(40f, 80f, 120f), 100))
        assertEquals(0, TextPagination.measuredLine(floatArrayOf(400f, 800f), 100))
    }

    @Test fun splittingNeverDropsSurrogatePairAndLegacyResumeUsesSourceOffsets() {
        val source = "甲\uD83D\uDE03乙"
        val page = TextPagination.page(source, 1, 2)
        assertEquals(TextPage(1, 3), page)
        assertEquals("😃", TextPagination.displayText(source, page))
        assertEquals(0, TextPagination.legacyIndex("甲\n乙", 0))
        assertEquals(2, TextPagination.legacyOffset("甲\n乙", 1))
    }
}
