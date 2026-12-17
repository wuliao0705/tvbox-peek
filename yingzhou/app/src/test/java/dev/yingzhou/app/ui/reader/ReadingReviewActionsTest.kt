package dev.yingzhou.app.ui.reader

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/**
 * 番茄共读 review-entry regressions: untitled paragraph bubbles and the
 * chapter-end card must keep their declared kind (not collapse into book
 * discussion via the 查看讨论 placeholder), and neither may be crowded
 * out by the per-paragraph bubble flood.
 */
class ReadingReviewActionsTest {
    private fun script(mode: String, id: Int): String {
        val ctx = """{"mode":"$mode","bid":"7617740782291651646","cid":"7617742168819515966","pid":$id}"""
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(ctx.toByteArray())
        return """fq3Tap("$token",java)"""
    }

    @Test fun chapterAndBookSurviveParagraphFlood() {
        val array = JSONArray()
        // 125 paragraph bubbles first, chapter card last, like 《骇夜》 ch.1.
        for (i in 0 until 125) array.put(JSONObject().put("script", script("paragraph", i)))
        array.put(JSONObject().put("script", script("chapter", 0)))
        array.put(JSONObject().put("title", "💬 书籍讨论　评论与回复 ›")
            .put("script", script("book", 0)))
        val rows = readingBookActions(array.toString(), "")
        assertEquals("book", rows.first().reviewKind())
        assertTrue(rows.any { it.reviewKind() == "chapter" })
        assertEquals(12, rows.count { it.reviewKind() == "paragraph" })
        assertEquals("本章说", rows.first { it.reviewKind() == "chapter" }.title)
        assertEquals("段评", rows.first { it.reviewKind() == "paragraph" }.title)
    }

    @Test fun declaredModeBeatsPlaceholderAndLabel() {
        assertEquals("paragraph", BookAction("查看讨论", script("paragraph", 3)).reviewKind())
        assertEquals("chapter", BookAction("查看讨论", script("chapter", 0)).reviewKind())
        assertFalse(BookAction("查看讨论", script("paragraph", 3)).isBookDiscussion())
        assertTrue(BookAction("💬 书籍讨论　评论与回复 ›", script("book", 0)).isBookDiscussion())
        assertEquals("chapter", BookAction("本章说", "openChapter()").reviewKind())
        assertEquals(null, BookAction("查看讨论", "openOther()").reviewKind())
    }

    @Test fun cspStaysInsideHeadAfterDoctype() {
        val panel = "<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\">" +
            "<title>评论</title></head><body>正文</body></html>"
        val html = sourcePageHtml(panel)
        assertTrue(html.startsWith("<!doctype html>"))
        val headAt = html.indexOf("<head")
        val cspAt = html.indexOf("Content-Security-Policy")
        assertTrue(cspAt > headAt)
        assertTrue(cspAt < html.indexOf("<meta charset"))
        // Fragments without a head still get the CSP prepended.
        assertTrue(sourcePageHtml("<p>片段</p>").startsWith("<meta http-equiv="))
    }

    @Test fun webViewResultScriptKeepsExpressionAndReturnForms() {
        // Expression-style JS (no return) must go through eval completion value;
        // statement-style JS with return must keep the function-body fallback.
        val expression = webViewResultScript("document.title")
        assertTrue(expression.contains("eval(\"document.title\")"))
        val statement = webViewResultScript("var x = 1; return x;")
        assertTrue(statement.contains("return x;"))
        assertTrue(statement.contains("catch(e2)"))
    }
}
