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

    @Test fun splittingNeverDropsSurrogatePairAndLegacyResumeUsesSourceOffsets() {
        val source = "甲\uD83D\uDE03乙"
        val page = TextPagination.page(source, 1, 2)
        assertEquals(TextPage(1, 3), page)
        assertEquals("😃", TextPagination.displayText(source, page))
        assertEquals(0, TextPagination.legacyIndex("甲\n乙", 0))
        assertEquals(2, TextPagination.legacyOffset("甲\n乙", 1))
    }
}
