package dev.yingzhou.app.ui.htmlzone

import dev.yingzhou.app.cloudpan.CloudPanProvider
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class HtmlZoneTest {
    @Test fun bridgeInjectsIntoHeadBeforePageScripts() {
        val out = HtmlBridgeScript.inject(
            "<html><head><title>x</title><script>window.fm.req()</script></head></html>",
        )
        assertTrue(out.indexOf("window.fm=fm") in 0 until out.indexOf("window.fm.req()"))
        assertTrue(HtmlBridgeScript.JS.contains("fongmiClient"))
        assertTrue(HtmlBridgeScript.JS.contains("vodInline"))
        // 网盘三件套真接原生，不再是 JS 假桩。
        assertTrue(HtmlBridgeScript.JS.contains("panCheck"))
        assertTrue(HtmlBridgeScript.JS.contains("panLogin"))
        assertTrue(HtmlBridgeScript.JS.contains("panStatus"))
    }

    @Test fun builtinPagesCoverUserZip() {
        assertEquals(
            listOf("哔哩哔哩", "YouTube", "盘链", "Pomo"),
            HtmlPages.builtin.map { it.title },
        )
        assertTrue(HtmlPages.builtin.all { it.asset.startsWith("htmlzone/") })
    }

    @Test fun episodeTokenV2KeepsResolveMetaAndHeaders() {
        val ep = HtmlEpisode(
            name = "第3集", url = "meep://2",
            pageUrl = "https://example.com/play/3", resolve = true,
            format = "application/dash+xml",
            headers = mapOf("Referer" to "https://example.com/"),
            extJson = "{\"sid\":1}",
        )
        val decoded = HtmlTokenCodec.decode(HtmlTokenCodec.encode(ep, "html-abc"))
        assertEquals(ep, decoded.episode)
        assertEquals("html-abc", decoded.session)
    }

    @Test fun episodeTokenLegacyHeadersStillReadable() {
        val decoded = HtmlTokenCodec.decode(
            "https://example.com/a.m3u8\u0001{\"Referer\":\"https://example.com/\"}",
        )
        assertEquals("https://example.com/a.m3u8", decoded.episode.url)
        assertEquals("https://example.com/", decoded.episode.headers["Referer"])
        assertFalse(decoded.episode.resolve)
        assertEquals(
            "https://example.com/b.mp4",
            HtmlTokenCodec.decode("https://example.com/b.mp4").episode.url,
        )
    }

    @Test fun restoreKindClassifiesAddresses() {
        assertEquals(
            HtmlRestoreRules.Kind.DATA_MEDIA,
            HtmlRestoreRules.kindOf("data:application/dash+xml;base64,PD94="),
        )
        assertEquals(
            HtmlRestoreRules.Kind.DIRECT,
            HtmlRestoreRules.kindOf("https://cdn.example.com/a.m3u8?token=1"),
        )
        assertEquals(
            HtmlRestoreRules.Kind.PAGE,
            HtmlRestoreRules.kindOf("https://example.com/vodplay/123-1-1"),
        )
        assertEquals(
            HtmlRestoreRules.Kind.PAN_SHARE,
            HtmlRestoreRules.kindOf("https://pan.quark.cn/s/abc123"),
        )
        assertEquals(
            HtmlRestoreRules.Kind.MAGNET,
            HtmlRestoreRules.kindOf("magnet:?xt=urn:btih:abc"),
        )
        assertEquals(
            HtmlRestoreRules.Kind.UNKNOWN_SCHEME,
            HtmlRestoreRules.kindOf("meep://0"),
        )
        assertEquals(HtmlRestoreRules.Kind.EMPTY, HtmlRestoreRules.kindOf("  "))
    }

    @Test fun dataManifestFormatFromMime() {
        assertEquals(
            "application/dash+xml",
            HtmlRestoreRules.dataFormat("data:application/dash+xml;base64,PD94="),
        )
        assertEquals(
            "application/x-mpegURL",
            HtmlRestoreRules.dataFormat("data:application/vnd.apple.mpegurl;base64,I0VY"),
        )
        assertEquals(
            "hls",
            HtmlRestoreRules.dataFormat("data:application/dash+xml;base64,PD94=", "hls"),
        )
    }

    @Test fun reqRetriesOnlyIdempotentTransientFailures() {
        val closed = IOException("connection closed")
        assertTrue(HtmlReqPolicy.shouldRetry("GET", 1, null, closed))
        assertTrue(HtmlReqPolicy.shouldRetry("GET", 2, 503, null))
        assertFalse(HtmlReqPolicy.shouldRetry("GET", 3, null, closed))
        assertFalse(HtmlReqPolicy.shouldRetry("POST", 1, null, closed))
        assertFalse(HtmlReqPolicy.shouldRetry("GET", 1, 404, null))
        assertEquals(3, HtmlReqPolicy.maxAttempts("GET"))
        assertEquals(1, HtmlReqPolicy.maxAttempts("POST"))
        assertTrue(HtmlReqPolicy.friendlyError(closed, 3).contains("已重试 3 次"))
        assertFalse(HtmlReqPolicy.friendlyError(closed, 3).startsWith("connection closed"))
    }

    @Test fun reqTimeoutSecondsAndMillis() {
        assertEquals(20L, HtmlReqPolicy.timeoutSeconds(20))
        assertEquals(20L, HtmlReqPolicy.timeoutSeconds(20000))
        assertEquals(3L, HtmlReqPolicy.timeoutSeconds(1))
        assertEquals(60L, HtmlReqPolicy.timeoutSeconds(600))
        assertEquals(20L, HtmlReqPolicy.timeoutSeconds(0))
    }

    @Test fun panCheckStatesAreHonest() {
        // 未识别：unsupported（页面会剔除，属实）
        assertEquals("unsupported", HtmlPanCheckRules.state(false, 200, ""))
        // 确证失效才 bad
        assertEquals("bad", HtmlPanCheckRules.state(true, 404, ""))
        assertEquals("bad", HtmlPanCheckRules.state(true, 200, "该分享链接已失效"))
        // 页面活着/探测不通：uncertain，不误删、不冒充可播
        assertEquals("uncertain", HtmlPanCheckRules.state(true, 200, "夸克网盘分享"))
        assertEquals("uncertain", HtmlPanCheckRules.state(true, null, ""))
        assertEquals("uncertain", HtmlPanCheckRules.state(true, 403, ""))
    }

    @Test fun panTypeMappingRoundTrip() {
        assertEquals(CloudPanProvider.QUARK, HtmlPanCheckRules.providerOfType("quark"))
        assertEquals(CloudPanProvider.PAN115, HtmlPanCheckRules.providerOfType("115"))
        assertEquals(CloudPanProvider.MOBILE139, HtmlPanCheckRules.providerOfType("mobile"))
        assertEquals(CloudPanProvider.UNKNOWN, HtmlPanCheckRules.providerOfType("http"))
        CloudPanProvider.entries.forEach { provider ->
            if (provider != CloudPanProvider.UNKNOWN) {
                assertEquals(
                    provider,
                    HtmlPanCheckRules.providerOfType(HtmlPanCheckRules.typeOfProvider(provider)),
                )
            }
        }
    }
}
