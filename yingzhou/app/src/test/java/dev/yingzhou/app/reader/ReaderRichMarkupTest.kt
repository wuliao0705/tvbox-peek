package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Empty rich-text blocks must not become blank pages in the paged WebView. */
class ReaderRichMarkupTest {
    private fun occurrences(haystack: String, needle: String): Int =
        haystack.split(needle).size - 1

    @Test fun leadingAndTrailingEmptyRunsAreRemovedInteriorKeepsOne() {
        val gaps = "<p><br></p>".repeat(20)
        val html = gaps + "<p>第一段正文</p>" + "<p><br></p>".repeat(5) +
            "<p>第二段正文</p>" + "<p> </p>".repeat(7)
        val body = ReaderRichMarkup.prepare(html).body
        assertTrue(body.startsWith("<p>第一段正文</p>"))
        assertTrue(body.endsWith("<p>第二段正文</p>"))
        assertEquals(1, occurrences(body, "<p><br></p>"))
    }

    @Test fun whitespaceAndInvisibleOnlyBlocksCountAsEmpty() {
        val html = "<p>\u00A0\u3000</p><p>\u200B\uFEFF</p><div> </div>" +
            "<p>正文</p><p>\u200B</p><p>\u00A0</p><p>续文</p>"
        val body = ReaderRichMarkup.prepare(html).body
        assertTrue(body.startsWith("<p>正文</p>"))
        // 正文 + one kept interior spacer + 续文
        assertEquals(3, occurrences(body, "<p>"))
    }

    @Test fun nestedEmptyWrappersCollapse() {
        val html = "<div><p><br></p><p></p></div><p>正文</p><div><div><p> </p></div></div>"
        val body = ReaderRichMarkup.prepare(html).body
        assertEquals("<p>正文</p>", body)
    }

    @Test fun imageAndActionBlocksAreKept() {
        val html = "<p><br></p>".repeat(3) +
            "<p><img src=\"https://example.invalid/a.jpg\"></p>" +
            "<p><br></p>".repeat(3) +
            "<p onclick=\"showComments()\"><br></p>" +
            "<p>正文</p>"
        val document = ReaderRichMarkup.prepare(html, actions = "[{\"script\":\"showComments()\"}]")
        assertTrue(document.body.contains("data-yz-image"))
        assertTrue(document.body.contains("data-yz-action"))
        assertEquals(1, document.images.size)
        assertEquals(1, document.scripts.size)
        // The image paragraph is content, so the run before it is an edge run and goes.
        assertTrue(document.body.startsWith("<p><img"))
    }

    @Test fun blankCachedDocumentIsNotUsable() {
        assertFalse(ReaderChapterCache.isUsable(ResolvedDocument.Text("第1章", "  \n\u3000\u200B")))
        assertFalse(ReaderChapterCache.isUsable(ResolvedDocument.Images("第1话", emptyList())))
        assertTrue(ReaderChapterCache.isUsable(ResolvedDocument.Text("第1章", "正文")))
        assertTrue(ReaderChapterCache.isUsable(
            ResolvedDocument.Images("第1话", listOf("https://example.invalid/1.jpg"))))
    }

    @Test fun longChapterKeepsEveryBubbleAndChapterCardClickable() {
        // 600 paragraph bubbles then the chapter-end card: past the old 512
        // action cap the card rendered but lost its click mapping.
        val html = buildString {
            for (i in 0 until 600) {
                append("<p>第").append(i).append("段正文")
                append("<img src=\"https://example.invalid/b.png,{&quot;click&quot;:&quot;fq3Tap(\\&quot;p")
                append(i).append("\\&quot;,java)&quot;,&quot;style&quot;:&quot;text&quot;}\"></p>")
            }
            append("<p><img src=\"https://example.invalid/card.png,{&quot;click&quot;:&quot;fq3Tap(\\&quot;chapter\\&quot;,java)&quot;,&quot;style&quot;:&quot;FULL&quot;}\"></p>")
        }
        val document = ReaderRichMarkup.prepare(html)
        assertEquals(601, document.scripts.size)
        assertEquals(601, occurrences(document.body, "data-yz-action"))
        assertTrue(document.scripts.values.any { "chapter" in it })
    }

    @Test fun splitOptionsHandlesNestedHeadersObject() {
        val (url, options) = ReaderRichMarkup.splitOptions(
            "https://example.invalid/a.jpg,{\"headers\":{\"User-Agent\":\"UA\"}," +
                "\"click\":\"openComments()\",\"style\":\"FULL\"}")
        assertEquals("https://example.invalid/a.jpg", url)
        assertEquals("openComments()", options?.optString("click"))
        assertEquals("FULL", options?.optString("style"))
        val (plain, none) = ReaderRichMarkup.splitOptions("https://example.invalid/a.jpg")
        assertEquals("https://example.invalid/a.jpg", plain)
        assertEquals(null, none)
    }

    @Test fun normalParagraphsAndSingleSpacerSurvive() {
        val html = "<p>甲</p><p><br></p><p>乙</p>"
        val body = ReaderRichMarkup.prepare(html).body
        assertEquals(html, body)
        assertFalse(ReaderRichMarkup.prepare("<p>甲</p><br><br><br><p>乙</p>").body
            .contains("<br><br>"))
    }
}
