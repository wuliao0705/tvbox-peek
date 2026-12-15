package dev.yingzhou.app.wechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WxTest {

    @Test fun linkParserExtractsParamsAndCanonical() {
        val ref = WxLinkParser.parse(
            "分享 https://mp.weixin.qq.com/s?__biz=MzA3&mid=2247&idx=1&sn=abc&chksm=xyz&scene=21 好看",
        )!!
        assertEquals("MzA3", ref.biz)
        assertEquals("2247", ref.mid)
        assertEquals(
            "https://mp.weixin.qq.com/s?__biz=MzA3&mid=2247&idx=1&sn=abc",
            ref.canonicalUrl,
        )
        assertNull(WxLinkParser.parse("https://example.com/s?__biz=x"))
    }

    @Test fun parseArticleVideos() {
        val html = """
            <html><head>
            <meta property="og:title" content="标题 &amp; 测试">
            <meta property="og:image" content="https://mmbiz.qpic.cn/cover.jpg">
            <meta property="og:description" content="摘要">
            </head><body>
            <a id="js_name" href="javascript:void(0);">测试公众号</a>
            <iframe class="video_iframe" data-mpvid="wxv_123"></iframe>
            <script>var videoUrl = "https://mpvideo.qpic.cn/abc.mp4?token=1";</script>
            </body></html>
        """.trimIndent()
        val article = WxParser.parseArticle(
            html, WxArticleRef(biz = "MzA3", url = "https://mp.weixin.qq.com/s?__biz=MzA3"),
        )
        assertEquals("标题 & 测试", article.title)
        assertEquals("测试公众号", article.accountName)
        assertEquals(1, article.videos.size)
        assertTrue(article.videos[0].url.startsWith("https://mpvideo.qpic.cn/"))
        assertEquals("wxv_123", article.videos[0].vid)
    }

    @Test fun vidOnlyAndDiagnose() {
        val videos = WxParser.parseVideos(
            """<iframe class="video_iframe" data-mpvid="wxv_9"></iframe>""",
        )
        assertEquals(1, videos.size)
        assertEquals("", videos[0].url)
        assertEquals("wxv_9", videos[0].vid)
        assertTrue(WxParser.diagnose("该内容已被发布者删除").contains("删除"))
        assertEquals("", WxParser.diagnose("<html>正常文章</html>"))
    }
}
