package dev.yingzhou.app.jar

import com.github.catvod.crawler.Spider
import com.github.catvod.crawler.SpiderApi
import com.google.gson.JsonArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream

/**
 * FongMi CatVodSpider bridge semantics: unimplemented content methods are
 * empty results, never UnsupportedOperationException. Regression coverage for
 * Guard-packaged jars (aiwex config) whose inner spider may leave
 * detailContent unimplemented while PeekPro/FongMi surface it as empty.
 */
class SpiderBridgeTest {

    private class BareSpider : Spider()

    private class SearchOnlySpider : Spider() {
        override fun searchContent(key: String, quick: Boolean): String =
            """{"list":[{"vod_id":"1","vod_name":"$key"}]}"""
    }

    /** Mirrors BaseSpiderGuard: delegates every content call to an inner spider. */
    private class GuardSpider(private val inner: Spider) : Spider() {
        override fun detailContent(ids: MutableList<String>): String = inner.detailContent(ids)
        override fun homeContent(filter: Boolean): String = inner.homeContent(filter)
    }

    private fun api() = object : SpiderApi() {
        override fun getAddress(local: Boolean): String = "http://127.0.0.1:1"
        override fun getPort(): String = "1"
        override fun log(message: String) {}
        override fun multiReq(requests: JsonArray): String = "[]"
        override fun webParse(url: String, headers: String): String = "{}"
    }

    @Test fun unimplementedContentMethodsReturnEmptyResults() {
        val spider = BareSpider()
        assertEquals(0, JSONObject(spider.homeContent(true)).getJSONArray("class").length())
        assertEquals(0, JSONObject(spider.homeVideoContent()).getJSONArray("list").length())
        assertEquals(0, JSONObject(spider.categoryContent("1", "1", true, HashMap())).getJSONArray("list").length())
        assertEquals(0, JSONObject(spider.detailContent(listOf("42"))).getJSONArray("list").length())
        assertEquals(0, JSONObject(spider.searchContent("x", false)).getJSONArray("list").length())
        assertEquals(0, JSONObject(spider.searchContent("x", false, "2")).getJSONArray("list").length())
        assertEquals(0, JSONObject(spider.playerContent("f", "1", emptyList())).length())
        assertEquals("", spider.liveContent("http://example.com/live"))
        assertEquals(0, JSONObject(spider.action("a")).length())
        assertEquals(404, spider.proxy(emptyMap())[0])
        assertEquals(404, spider.proxyLocal(emptyMap())[0])
    }

    @Test fun pagedSearchFallsBackToUnpagedOverride() {
        val spider = SearchOnlySpider()
        val page = JSONObject(spider.searchContent("movie", false, "1"))
        assertEquals("movie", page.getJSONArray("list").getJSONObject(0).getString("vod_name"))
    }

    @Test fun guardDelegatingToBareInnerSpiderDoesNotThrow() {
        val guard = GuardSpider(BareSpider())
        assertEquals(0, JSONObject(guard.detailContent(mutableListOf("42"))).getJSONArray("list").length())
        assertEquals(0, JSONObject(guard.homeContent(true)).getJSONArray("class").length())
    }

    @Test fun bindHostPropagatesSiteKeyAndApiToInnerSpider() {
        val inner = BareSpider()
        val guard = GuardSpider(inner)
        val api = api()
        SpiderBridge.bindHost(guard, "site-1", api)
        assertEquals("site-1", guard.siteKey)
        assertEquals("site-1", inner.siteKey)
        val field = Spider::class.java.getDeclaredField("spiderApi").apply { isAccessible = true }
        assertSame(api, field.get(guard))
        assertSame(api, field.get(inner))
    }

    @Test fun blankSpiderOutputParsesAsEmptyObject() {
        assertEquals(0, SpiderBridge.parseResult(null).length())
        assertEquals(0, SpiderBridge.parseResult("").length())
        assertEquals(0, SpiderBridge.parseResult("  ").length())
        assertEquals(0, SpiderBridge.parseResult("""{"list":[]}""").getJSONArray("list").length())
    }

    @Test fun proxyNotFoundIs404Triple() {
        val result = SpiderBridge.proxyNotFound()
        assertEquals(3, result.size)
        assertEquals(404, result[0])
        assertTrue(result[2] is InputStream)
    }

    @Test fun proxyUrlUsesNormalizableProxyScheme() {
        val url = BareSpider().proxyUrl(mapOf("do" to "jar", "siteKey" to "x", "url" to "a b"))
        assertTrue(url.startsWith("proxy://?do=jar"))
        assertTrue(url.contains("url=a+b"))
        assertTrue(!url.contains("siteKey"))
    }
}
