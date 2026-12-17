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

    @Test fun segmentStatsCountsBlankSegmentsAndBoundaries() {
        // Blank-line chapter: blank segments paint nothing in the renderer, only
        // spacers; pagination measures paragraphs exactly instead of estimating.
        val blankHeavy = "第一段\n\n第二段\n\n第三段"
        assertEquals(TextPagination.SegmentStats(5, 2), TextPagination.segmentStats(blankHeavy))
        // Single-newline short paragraphs: every boundary is a spacer.
        val spacerHeavy = "甲\n乙\n丙\n丁"
        assertEquals(TextPagination.SegmentStats(4, 0), TextPagination.segmentStats(spacerHeavy))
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

    /**
     * Density sweep of the budget iteration: body(avail) is stepwise in whole
     * paragraph units, layoutUnit/renderUnit encode the typesetting density
     * (phantom dialogue ~0.25, indent=0 + paragraph spacing >= line spacing
     * >= 2, where the old deficit step oscillated to a one-line page).
     */
    @Test fun budgetIterationFillsPageAtAnyDensity() {
        val line = 40f
        val budget = 1600
        // layoutUnit to renderUnit per paragraph unit.
        val densities = listOf(
            160 to 40,   // dialogue, blank-line separated, phantom lines, no spacer
            125 to 45,   // dialogue, default typesetting
            165 to 200,  // indent=0, default paragraph spacing (density > 1)
            40 to 80,    // indent=0, paragraph spacing == line spacing (density 2)
            40 to 120,   // indent=0, paragraph spacing 2, line spacing 1 (density 3)
            40 to 40,    // long paragraphs, no boundaries in play
        )
        for ((layoutUnit, renderUnit) in densities) {
            var avail = budget
            var lo: Int? = null
            var hi: Int? = null
            var previousUnits = -1
            val candidates = ArrayList<TextPagination.MeasuredCandidate>()
            while (candidates.size < 16) {
                val units = maxOf(1, avail / layoutUnit)
                val body = units * renderUnit
                candidates += TextPagination.MeasuredCandidate(TextPage(0, units), body)
                if (body <= budget) lo = maxOf(lo ?: avail, avail)
                else hi = minOf(hi ?: avail, avail)
                val next = TextPagination.nextBudgetPx(avail, body, budget, lo, hi,
                    line, units == previousUnits) ?: break
                previousUnits = units
                if (next == avail) break
                avail = next
            }
            val chosen = TextPagination.chooseCandidate(candidates, budget)
            val chosenBody = candidates.first { it.range == chosen }.renderedPx
            assertTrue("density $layoutUnit/$renderUnit rounds=${candidates.size}",
                candidates.size <= 16)
            assertTrue("density $layoutUnit/$renderUnit overflow body=$chosenBody",
                chosenBody <= budget)
            // Full within one paragraph unit of granularity, never a stub page.
            assertTrue("density $layoutUnit/$renderUnit underfill body=$chosenBody",
                chosenBody >= budget - renderUnit)
        }
    }

    @Test fun budgetIterationStopsOnlyOnFittingUnderfill() {
        // Underfill within one line: converged.
        assertEquals(null, TextPagination.nextBudgetPx(1600, 1570, 1600, 1600, null, 40f, false))
        // Slight overflow: must keep iterating, else chooseCandidate falls back
        // to a far emptier fitting candidate.
        assertTrue(TextPagination.nextBudgetPx(4670, 1640, 1600, 1600, 4670, 40f, false) != null)
        // Bracket narrowed to one line: best fitting candidate already known.
        assertEquals(null, TextPagination.nextBudgetPx(1620, 1700, 1600, 1600, 1630, 40f, false))
        // A single line taller than the page: inherent, stop.
        assertEquals(null, TextPagination.nextBudgetPx(30, 90, 60, null, 30, 40f, false))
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
