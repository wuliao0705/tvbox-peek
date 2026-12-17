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
        // pan.login 支持对象参数；setChrome/ctrl 真接原生不再空转。
        assertTrue(HtmlBridgeScript.JS.contains("type.provider"))
        assertTrue(HtmlBridgeScript.JS.contains("setChrome"))
        // fm.res 真接网关 /webResource（不再原样返回垫片），ext.log/preload 真落原生。
        assertTrue(HtmlBridgeScript.JS.contains("YingzhouHtml.res"))
        assertTrue(HtmlBridgeScript.JS.contains("extLog"))
        assertTrue(HtmlBridgeScript.JS.contains("preloadArtwork"))
        assertTrue(HtmlBridgeScript.JS.contains("cacheKey"))
        // 发布页系（tmd.920410.xyz 及子站）靠 getViewport/fmsdk/fmviewport 判全屏。
        assertTrue(HtmlBridgeScript.JS.contains("getViewport"))
        assertTrue(HtmlBridgeScript.JS.contains("fmsdk"))
        assertTrue(HtmlBridgeScript.JS.contains("fmviewport"))
    }

    @Test fun bridgeInjectCarriesPageIdForCacheIsolation() {
        val out = HtmlBridgeScript.inject("<html><head></head></html>", "builtin:panlian")
        assertTrue(out.contains("window.__yzPageId=\"builtin:panlian\""))
        assertTrue(out.indexOf("__yzPageId") < out.indexOf("window.fm=fm"))
        val noHead = HtmlBridgeScript.inject("<!DOCTYPE html><html><body>x</body></html>")
        assertTrue(noHead.startsWith("<!DOCTYPE html>"))
        assertTrue(noHead.indexOf("window.fm=fm") > noHead.indexOf("<!DOCTYPE html>"))
    }

    @Test fun linkLoaderPrefetchRules() {
        assertTrue(HtmlLinkLoader.shouldPrefetch("https://example.com/page.html"))
        assertFalse(HtmlLinkLoader.shouldPrefetch("file:///sdcard/page.html"))
        assertTrue(HtmlLinkLoader.isHtmlContentType("text/html; charset=utf-8"))
        assertTrue(HtmlLinkLoader.isHtmlContentType(null))
        assertFalse(HtmlLinkLoader.isHtmlContentType("application/json"))
        assertFalse(HtmlLinkLoader.isHtmlContentType("text/plain"))
        assertFalse(HtmlLinkLoader.isHtmlContentType("video/mp4"))
    }

    @Test fun builtinPagesCoverUserZip() {
        assertEquals(
            listOf("哔哩哔哩", "YouTube", "盘链", "Pomo", "ARCHIVE // 998"),
            HtmlPages.builtin.map { it.title },
        )
        assertTrue(HtmlPages.builtin.dropLast(1).all { it.asset.startsWith("htmlzone/") })
        val tmd = HtmlPages.builtin.last()
        assertTrue(tmd.builtin)
        assertEquals("https://tmd.920410.xyz/", tmd.url)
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
        assertEquals(CloudPanProvider.GUANGYA, HtmlPanCheckRules.providerOfType("guangyapan"))
        assertEquals(CloudPanProvider.TIANYI, HtmlPanCheckRules.providerOfType("cloud189"))
        assertEquals(CloudPanProvider.ALIST, HtmlPanCheckRules.providerOfType("openlist"))
        // 光鸭分享域名能被识别，不再落到 UNKNOWN 假装不支持
        assertEquals(
            CloudPanProvider.GUANGYA,
            dev.yingzhou.app.cloudpan.CloudPanLinkParser
                .parse("https://www.guangyapan.com/s/abc123")?.provider,
        )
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
