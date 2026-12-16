package dev.yingzhou.app.ui.imaging

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageHeadersTest {
    @Test fun doubanPosterGetsRefererAndBrowserUa() {
        val headers = ImageHeaders.additions(
            "https://img3.doubanio.com/view/photo/m_ratio_poster/public/p1.jpg".toHttpUrl(),
            "okhttp/4.12.0", null)
        assertEquals("https://movie.douban.com/", headers["Referer"])
        assertEquals(ImageHeaders.BROWSER_UA, headers["User-Agent"])
    }

    @Test fun bangumiAndCmsGetOriginReferer() {
        assertEquals("https://bgm.tv/", ImageHeaders.additions(
            "https://lain.bgm.tv/pic/cover/l/1.jpg".toHttpUrl(), null, null)["Referer"])
        assertEquals("https://cdn.example.com/", ImageHeaders.additions(
            "https://cdn.example.com/pic/1.jpg".toHttpUrl(), null, null)["Referer"])
    }

    @Test fun explicitHeadersAreKept() {
        val headers = ImageHeaders.additions(
            "https://img3.doubanio.com/view/photo/m_ratio_poster/public/p1.jpg".toHttpUrl(),
            "Mozilla/5.0 Custom", "https://movie.douban.com/")
        assertTrue(headers.isEmpty())
    }

    @Test fun antiHotlinkRetrySwapsRefererStrategy() {
        val url = "https://cdn.example.com/pic/1.jpg".toHttpUrl()
        // Source Referer rejected -> retry with image origin.
        assertEquals("https://cdn.example.com/",
            ImageHeaders.retryReferer(url, "https://source.example.org/", 403))
        // Origin Referer rejected -> retry with no Referer.
        assertEquals("", ImageHeaders.retryReferer(url, "https://cdn.example.com/", 418))
        // Success / unrelated failures do not retry.
        assertEquals(null, ImageHeaders.retryReferer(url, "https://source.example.org/", 200))
        assertEquals(null, ImageHeaders.retryReferer(url, "https://source.example.org/", 404))
    }

    @Test fun coverUrlShapesAreParsedForCoil() {
        val protocolRelative = CoverUrl.parse("//cdn.example.com/a.jpg?x=1&amp;y=2")
        assertEquals("https://cdn.example.com/a.jpg?x=1&y=2", protocolRelative.url)
        val withHeaders = CoverUrl.parse(
            "https://cdn.example.com/a.jpg@headers:{\"Referer\":\"https://s.example.org/\"}")
        assertEquals("https://cdn.example.com/a.jpg", withHeaders.url)
        assertEquals("https://s.example.org/", withHeaders.headers["Referer"])
        val withOptions = CoverUrl.parse(
            "https://cdn.example.com/a.jpg,{\"headers\":{\"User-Agent\":\"UA\"}}",
            "{\"Referer\":\"https://s.example.org/\"}")
        assertEquals("https://cdn.example.com/a.jpg", withOptions.url)
        assertEquals("UA", withOptions.headers["User-Agent"])
        assertEquals("https://s.example.org/", withOptions.headers["Referer"])
        // Protocol-relative cover + relative external Referer: the Referer
        // must be completed against the normalized cover origin, not dropped.
        val relativeReferer = CoverUrl.parse("//cdn.example.com/a.jpg",
            "{\"Referer\":\"/book/123\"}")
        assertEquals("https://cdn.example.com/a.jpg", relativeReferer.url)
        assertEquals("https://cdn.example.com/book/123", relativeReferer.headers["Referer"])
        assertEquals("/b.jpg", CoverUrl.parse("/a.jpg 400w, /b.jpg 800w").url) // srcset 取最大
        assertEquals("data:image/png;base64,AA==",
            CoverUrl.parse("data:image/png;base64,AA==").url)
    }

    @Test fun refererCleaningAndCanonicalHeaders() {
        assertEquals("https://cdn.example.com/book/",
            CoverUrl.cleanReferer("/book/", "https://cdn.example.com/a.jpg"))
        assertEquals("https://source.example.org/",
            CoverUrl.cleanReferer("//source.example.org/", "https://cdn.example.com/a.jpg"))
        assertEquals("https://example.org/x",
            CoverUrl.cleanReferer("example.org/x", "https://cdn.example.com/a.jpg"))
        assertEquals(null, CoverUrl.cleanReferer("javascript:alert(1)", "https://cdn.example.com/a.jpg"))
        assertEquals(null, CoverUrl.cleanReferer("not a url", "https://cdn.example.com/a.jpg"))
        // Lowercase referer canonicalises instead of duplicating; relative
        // referer completes against the cover origin.
        val parsed = CoverUrl.parse("https://cdn.example.com/a.jpg",
            "{\"referer\":\"/book/\",\"user-agent\":\"UA\"}")
        assertEquals("https://cdn.example.com/book/", parsed.headers["Referer"])
        assertEquals("UA", parsed.headers["User-Agent"])
        assertEquals(2, parsed.headers.size)
        // Backslash protocol-relative covers and junk values.
        assertEquals("https://cdn.example.com/a.jpg",
            CoverUrl.parse("\\\\cdn.example.com\\a.jpg").url)
        assertEquals("", CoverUrl.parse("null").url)
    }

    @Test fun junkExplicitRefererIsReplacedByDerived() {
        val headers = ImageHeaders.additions(
            "https://cdn.example.com/pic/1.jpg".toHttpUrl(), "Mozilla/5.0", "not a url")
        assertEquals("https://cdn.example.com/", headers["Referer"])
    }
}
