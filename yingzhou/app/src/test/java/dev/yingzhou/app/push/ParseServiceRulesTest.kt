package dev.yingzhou.app.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParseServiceRulesTest {

    private fun svc(name: String, type: Int, flags: List<String> = emptyList()) =
        ParseServiceRules.Service(name, "https://jx.example.com/$name?url=", type, flags)

    @Test fun flagMatching() {
        assertTrue(ParseServiceRules.flagMatches(svc("通用", 1), "qq"))
        assertTrue(ParseServiceRules.flagMatches(svc("腾讯", 1, listOf("qq")), "QQ"))
        assertTrue(ParseServiceRules.flagMatches(svc("腾讯", 1, listOf("qq")), "qq线"))
        assertFalse(ParseServiceRules.flagMatches(svc("优酷", 1, listOf("youku")), "qq"))
        assertFalse(ParseServiceRules.flagMatches(svc("优酷", 1, listOf("youku")), ""))
    }

    @Test fun orderedPutsMatchedJsonFirstAndSkipsMismatched() {
        val services = listOf(
            svc("优酷解析", 1, listOf("youku")),
            svc("通用解析", 1),
            svc("腾讯解析", 1, listOf("qq")),
            svc("网页解析", 0),
        )
        val (json, web) = ParseServiceRules.ordered(services, "qq")
        assertEquals(listOf("腾讯解析", "通用解析"), json.map { it.name })
        assertEquals("网页解析", web?.name)
    }

    @Test fun orderedFallsBackToMismatchedWhenNothingElse() {
        val (json, web) = ParseServiceRules.ordered(
            listOf(svc("优酷解析", 1, listOf("youku")), svc("优酷网页", 0, listOf("youku"))), "qq")
        assertEquals(listOf("优酷解析"), json.map { it.name })
        assertNull(web)
    }

    @Test fun targetUrlPlaceholderAndAppend() {
        assertEquals("https://jx.example.com/?u=ENC",
            ParseServiceRules.targetUrl("https://jx.example.com/?u={url}", "x") { "ENC" })
        assertEquals("https://jx.example.com/?url=ENC",
            ParseServiceRules.targetUrl("https://jx.example.com/?url=", "x") { "ENC" })
    }
}
