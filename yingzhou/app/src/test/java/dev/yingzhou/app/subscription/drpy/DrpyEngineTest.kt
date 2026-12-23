package dev.yingzhou.app.subscription.drpy

import org.junit.Assert.*
import org.junit.Test

// drpy 经典规则引擎单测：假 fetcher 不联网（未本地运行，随打包跑全量）。
class DrpyEngineTest {
    private val pages = mapOf(
        "https://example.com/" to """
            <html><body>
            <div class="item"><a href="/vod/1.html"><img src="/p1.jpg">
            <span class="t">片一</span><span class="r">更新至3集</span></a></div>
            <div class="item"><a href="/vod/2.html"><img src="/p2.jpg">
            <span class="t">片二</span><span class="r">全10集</span></a></div>
            </body></html>""",
        "https://example.com/list/movie/1.html" to """
            <html><body>
            <div class="item"><a href="/vod/9.html"><img src="/p9.jpg">
            <span class="t">分类片</span><span class="r">HD</span></a></div>
            </body></html>""",
        "https://example.com/vod/1.html" to """
            <html><body>
            <h1>片一</h1><img class="poster" src="/big1.jpg">
            <div class="desc">更新至3集;2024;大陆;演员甲;导演乙</div>
            <div class="content">简介文字</div>
            <div class="tabs"><a>线路A</a><a>线路B</a></div>
            <div class="eps0"><a href="https://cdn.example.com/1.m3u8">第1集</a>
            <a href="https://cdn.example.com/2.m3u8">第2集</a></div>
            <div class="eps1"><a href="/play/1">第1集</a></div>
            </body></html>""",
        "https://example.com/search/%E7%89%87/1.html" to """
            <html><body>
            <div class="item"><a href="/vod/1.html"><img src="/p1.jpg">
            <span class="t">片一</span><span class="r">更新至3集</span></a></div>
            </body></html>""",
    )

    private val script = """
        var rule = {
          title: '示例', host: 'https://example.com',
          url: '/list/fyclass/fypage.html',
          searchUrl: '/search/**/fypage.html',
          searchable: 2,
          class_name: '电影&电视剧', class_url: 'movie&tv',
          推荐: '.item;a .t&&Text;img&&src;.r&&Text;a&&href',
          一级: '.item;a .t&&Text;img&&src;.r&&Text;a&&href',
          二级: {
            title: 'h1&&Text', img: '.poster&&src',
            desc: '.desc&&Text', content: '.content&&Text',
            tabs: '.tabs a&&Text', lists: '.eps#id a'
          },
          搜索: '.item;a .t&&Text;img&&src;.r&&Text;a&&href'
        };
    """.trimIndent()

    private fun engine() = DrpyEngine(script, fetcher = DrpyFetcher { url, _, _, _ ->
        pages[url] ?: throw DrpyException("404 $url")
    })

    @Test fun homeClassesAndRecommend() {
        val home = engine().home()
        assertEquals(listOf("电影", "电视剧"), home.classes.map { it.typeName })
        assertEquals(2, home.list.size)
        assertEquals("片一", home.list[0].vodName)
        assertEquals("https://example.com/vod/1.html", home.list[0].vodId)
        assertEquals("https://example.com/p1.jpg", home.list[0].vodPic)
    }

    @Test fun categoryAndSearch() {
        assertEquals("分类片", engine().category("movie", 1).list.single().vodName)
        assertEquals("片一", engine().search("片", 1).list.single().vodName)
    }

    @Test fun detailTabsAndEpisodes() {
        val vod = engine().detail("https://example.com/vod/1.html")!!
        assertEquals("片一", vod.vodName)
        assertEquals("2024", vod.vodYear)
        assertEquals("演员甲", vod.vodActor)
        assertEquals("线路A\$\$\$线路B", vod.vodPlayFrom)
        assertTrue(vod.vodPlayUrl.contains("第1集\$https://cdn.example.com/1.m3u8"))
        assertTrue(vod.vodPlayUrl.contains("\$\$\$第1集\$https://example.com/play/1"))
    }

    @Test fun playDirectAndLazy() {
        val direct = engine().play("线路A", "https://cdn.example.com/1.m3u8")
        assertEquals(0, direct.parse)
        val lazyScript = script.replace("搜索:", "lazy: function() { return {parse: 0, url: input}; }, 搜索:")
        val lazy = DrpyEngine(lazyScript, fetcher = DrpyFetcher { _, _, _, _ -> "" })
            .play("线路A", "https://cdn.example.com/x.m3u8")
        assertEquals("https://cdn.example.com/x.m3u8", lazy.url)
        assertEquals(0, lazy.parse)
    }

    @Test fun unsupportedFormsRejectedClearly() {
        assertNotNull(DrpyRules.unsupportedFeature(
            "var rule = {}; async function f() { await g(); }"))
        assertNotNull(DrpyRules.unsupportedFeature(
            "const cheerio = require('cheerio'); var rule = {};"))
        assertNotNull(DrpyRules.unsupportedFeature("var x = 1;"))
        // 正文字符串里的 async 不误判
        assertNull(DrpyRules.unsupportedFeature(
            "var rule = {title: 'async cheerio 站'};"))
    }

    @Test fun urlTemplateOptionalSegment() {
        assertEquals("https://example.com/list/movie.html",
            DrpyRules.buildUrl("/list/fyclass[/fypage].html",
                "https://example.com", fyclass = "movie", fypage = 1))
        assertEquals("https://example.com/list/movie/2.html",
            DrpyRules.buildUrl("/list/fyclass[/fypage].html",
                "https://example.com", fyclass = "movie", fypage = 2))
    }

    @Test fun base64RoundTrip() {
        val raw = "映舟 drpy 测试".toByteArray(Charsets.UTF_8)
        assertArrayEquals(raw, Base64Codec.decode(Base64Codec.encode(raw)))
    }
}
