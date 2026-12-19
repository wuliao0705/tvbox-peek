package dev.yingzhou.app.ui.htmlzone

import org.junit.Assert.*
import org.junit.Test

/** HTML 界面删除后保留的旧历史还原层单测：token 兼容与地址分类。 */
class HtmlZoneTest {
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
        // 油管单流 googlevideo 无扩展名直链：声明 video/mp4 按直链，
        // 不声明仍按网页（送嗅探），声明不能把网盘分享页洗成直链。
        assertEquals(
            HtmlRestoreRules.Kind.DIRECT,
            HtmlRestoreRules.kindOf(
                "https://rr1---sn.example.googlevideo.com/videoplayback?id=x", "video/mp4"),
        )
        assertEquals(
            HtmlRestoreRules.Kind.PAGE,
            HtmlRestoreRules.kindOf(
                "https://rr1---sn.example.googlevideo.com/videoplayback?id=x"),
        )
        assertEquals(
            HtmlRestoreRules.Kind.PAN_SHARE,
            HtmlRestoreRules.kindOf("https://pan.quark.cn/s/abc123", "video/mp4"),
        )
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
}
