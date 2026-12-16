package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookUrlMatchRulesTest {
    private fun candidate(id: String, url: String, pattern: String = "", enabled: Boolean = true) =
        UrlSourceCandidate(id, "源$id", url, pattern, enabled)

    @Test fun extractFromShareTextAndBareHost() {
        assertEquals("https://example.com/book/1",
            extractBookUrl("推荐《某书》 https://example.com/book/1，快看"))
        assertEquals("https://example.com/book/1", extractBookUrl("example.com/book/1"))
        assertNull(extractBookUrl("只是书名"))
        assertNull(extractBookUrl("https://localhost/book/1"))
        assertNull(extractBookUrl(""))
    }

    @Test fun patternFullBeatsDomain() {
        val sources = listOf(
            candidate("domain", "https://example.com"),
            candidate("pattern", "https://other.com", """https://example\.com/book/\d+"""),
        )
        val match = matchBookUrl("https://example.com/book/42", sources)
        assertTrue(match is BookUrlMatch.Matched)
        assertEquals("pattern", (match as BookUrlMatch.Matched).candidate.id)
        assertEquals(BookUrlMatchVia.PATTERN_FULL, match.via)
    }

    @Test fun patternPartialThenDomainSubdomain() {
        val partial = matchBookUrl("https://example.com/book/42?from=share",
            listOf(candidate("p", "https://other.com", """example\.com/book/\d+""")))
        assertEquals(BookUrlMatchVia.PATTERN_PART, (partial as BookUrlMatch.Matched).via)

        val domain = matchBookUrl("https://m.example.com/book/42",
            listOf(candidate("d", "https://www.example.com")))
        assertEquals(BookUrlMatchVia.DOMAIN, (domain as BookUrlMatch.Matched).via)
    }

    @Test fun ambiguousSameTierAsksUser() {
        val match = matchBookUrl("https://example.com/book/42", listOf(
            candidate("a", "https://example.com"), candidate("b", "https://example.com"),
        ))
        assertTrue(match is BookUrlMatch.Ambiguous)
        assertEquals(2, (match as BookUrlMatch.Ambiguous).candidates.size)
    }

    @Test fun disabledAndBrokenPatternSkipped() {
        val match = matchBookUrl("https://example.com/book/42", listOf(
            candidate("off", "https://example.com", enabled = false),
            candidate("broken", "https://example.com", "[unclosed"),
        ))
        // 坏正则跳过 pattern、仍可域名命中；禁用源不参与。
        assertEquals("broken", (match as BookUrlMatch.Matched).candidate.id)
    }

    @Test fun noMatchGivesReason() {
        val match = matchBookUrl("https://nowhere.example.org/book/1",
            listOf(candidate("a", "https://example.com")))
        assertTrue(match is BookUrlMatch.None)
        assertTrue(matchBookUrl("不是网址", listOf(candidate("a", "https://example.com")))
            is BookUrlMatch.None)
        assertTrue(matchBookUrl("https://example.com/book/1", emptyList()) is BookUrlMatch.None)
    }
}
