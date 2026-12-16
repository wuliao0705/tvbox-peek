package dev.yingzhou.app.ui.htmlzone

import org.junit.Assert.*
import org.junit.Test

class HtmlZoneTest {
    @Test fun bridgeInjectsIntoHeadBeforePageScripts() {
        val out = HtmlBridgeScript.inject(
            "<html><head><title>x</title><script>window.fm.req()</script></head></html>")
        assertTrue(out.indexOf("window.fm=fm") in 0 until out.indexOf("window.fm.req()"))
        assertTrue(HtmlBridgeScript.JS.contains("fongmiClient"))
        assertTrue(HtmlBridgeScript.JS.contains("vodInline"))
    }
    @Test fun builtinPagesCoverUserZip() {
        assertEquals(listOf("哔哩哔哩", "YouTube", "盘链", "Pomo"),
            HtmlPages.builtin.map { it.title })
        assertTrue(HtmlPages.builtin.all { it.asset.startsWith("htmlzone/") })
    }
    @Test fun episodeTokenKeepsHeaders() {
        val data = HtmlPlayback.resolveToken(
            "https://example.com/a.m3u8\u0001{\"Referer\":\"https://example.com/\"}")
        assertEquals("https://example.com/a.m3u8", data.url)
        assertEquals("https://example.com/", data.header["Referer"])
        assertEquals("https://example.com/b.mp4",
            HtmlPlayback.resolveToken("https://example.com/b.mp4").url)
    }
}
