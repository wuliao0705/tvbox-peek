package dev.yingzhou.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryRulesTest {

    @Test fun normalizeTrimsAndFlattensWhitespace() {
        assertEquals("三体 第一季", SearchHistoryRules.normalize("  三体\n第一季  "))
        assertEquals("", SearchHistoryRules.normalize("   "))
    }

    @Test fun normalizeNeverLeavesLoneSurrogate() {
        val long = "a".repeat(199) + "😀" + "b".repeat(50)
        val normalized = SearchHistoryRules.normalize(long)
        assertTrue(normalized.length <= 200)
        assertTrue(normalized.none { it in '\uD800'..'\uDBFF' })
    }

    @Test fun sanitizeDedupesCaseInsensitivelyKeepingNewest() {
        val raw = listOf("Avatar", "三体", "avatar", "  ", "三体")
        assertEquals(listOf("Avatar", "三体"), SearchHistoryRules.sanitize(raw))
    }

    @Test fun sanitizeCapsAtMaxEntries() {
        val raw = (1..50).map { "词$it" }
        assertEquals(SearchHistoryRules.MAX_ENTRIES, SearchHistoryRules.sanitize(raw).size)
    }

    @Test fun mergePutsNewWordFirstAndDedupes() {
        val entries = listOf("三体", "流浪地球")
        assertEquals(listOf("庆余年", "三体", "流浪地球"),
            SearchHistoryRules.merge(entries, "庆余年"))
        assertEquals(listOf("流浪地球", "三体"),
            SearchHistoryRules.merge(entries, "流浪地球"))
        assertEquals(listOf("AVATAR", "三体"),
            SearchHistoryRules.merge(listOf("三体", "avatar"), "AVATAR"))
    }

    @Test fun mergeBlankWordIsNoOp() {
        val entries = listOf("三体")
        assertEquals(entries, SearchHistoryRules.merge(entries, "   "))
    }
}
