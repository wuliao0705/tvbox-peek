package dev.yingzhou.app.subscription

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 猫源 bundle 契约：8 条推荐链接实测形态（7 条 md5 与 index.js 一致，1 条 404）。 */
class CatNodeSourceTest {
    @Test fun md5UrlDerivesJsUrl() {
        assertEquals("https://9280.kstore.vip/cat/index.js",
            CatNodeSource.jsUrlOf("https://9280.kstore.vip/cat/index.js.md5"))
        assertEquals("https://example.com/index.js",
            CatNodeSource.jsUrlOf("https://example.com/index.js"))
        assertEquals("", CatNodeSource.jsUrlOf("https://example.com/config.json"))
    }

    @Test fun bundleVerifyMd5() {
        val bytes = "hello".toByteArray()
        assertTrue(CatNodeSource.verify(bytes, "5d41402abc4b2a76b9719d911017c592"))
        assertFalse(CatNodeSource.verify(bytes, "d41d8cd98f00b204e9800998ecf8427e"))
        assertTrue(CatNodeSource.verify(bytes, ""))
    }

    @Test fun importDocumentCreatesCatNodeSite() {
        val config = SubscriptionParser.parse(
            "https://9280.kstore.vip/cat/index.js.md5",
            "b760e9e6d6b32749f979affdc680eaee")
        val site = config.sites.single()
        assertEquals(AdapterKind.CAT_NODE, site.kind)
        assertEquals("https://9280.kstore.vip/cat/index.js", site.spider)
        assertFalse(site.runtimeSupported)
        assertTrue(site.unsupportedReason.contains("Node"))
    }

    @Test fun badMd5BodyRejected() {
        assertEquals(null, CatNodeSource.bundleOf(
            "https://example.com/index.js.md5", "404: Not Found"))
    }

    @Test fun actionUrlAndCatalog() {
        assertEquals("http://127.0.0.1:9988/spider/douban/3/home",
            CatNodeSource.actionUrl("http://127.0.0.1:9988/", "/spider/douban/3", "home"))
        val sites = CatNodeSource.catalogSites(JSONObject(
            """{"sites":[{"key":"a","api":"/spider/a/3"},{"key":"b","api":"/spider/b/3"}]}"""))
        assertEquals(2, sites.size)
    }
}
