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
        assertTrue(site.runtimeSupported)
    }

    @Test fun catalogMultiShapeAndExpandedDocument() {
        val catalog = CatNodeSource.catalogSites(JSONObject(
            """{"video":{"sites":[{"key":"a","name":"站A","type":3,"api":"/spider/a/3"}]},
                "read":{"sites":[{"key":"b","name":"书B","type":10,"api":"/spider/b/10"}]}}"""))
        assertEquals(2, catalog.size)
        val doc = CatNodeSource.expandedDocument(
            "http://127.0.0.1:10723", "https://example.com/index.js", "abc", catalog)
        val config = SubscriptionParser.parse("https://example.com/index.js.md5", doc.toString())
        assertEquals(2, config.sites.size)
        assertTrue(config.sites.all { it.kind == AdapterKind.CAT_NODE && it.runtimeSupported })
        assertEquals("http://127.0.0.1:10723/spider/a/3", config.sites[0].api)
    }

    @Test fun mirrorUrlsGithubOnly() {
        val mirrors = CatNodeSource.mirrorUrls("https://github.com/a/b/releases/download/v1/x.zip")
        assertEquals("https://github.com/a/b/releases/download/v1/x.zip", mirrors.first())
        assertTrue(mirrors.size > 1 && mirrors.drop(1).all { it.endsWith(mirrors.first()) })
        assertEquals(listOf("https://example.com/index.js"),
            CatNodeSource.mirrorUrls("https://example.com/index.js"))
    }

    @Test fun mirrorUrlsUnwrapsGhfastPrefix() {
        val inner = "https://raw.githubusercontent.com/Darklessing/catvod/refs/heads/main/xuenai/index.js"
        val mirrors = CatNodeSource.mirrorUrls("https://ghfast.top/$inner")
        assertEquals("https://ghfast.top/$inner", mirrors.first())
        assertTrue(inner in mirrors)
        assertTrue(mirrors.none { it.contains("ghfast.top/https://ghfast") })
    }

    @Test fun splitUserInfoExtractsCredentials() {
        val (clean, userInfo) = CatNodeSource.splitUserInfo(
            "http://user:pass@example.com/index.js.md5")
        assertEquals("http://example.com/index.js.md5", clean)
        assertEquals("user:pass", userInfo)
        assertEquals("https://example.com/index.js" to "",
            CatNodeSource.splitUserInfo("https://example.com/index.js"))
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

    @Test fun md5SuffixMixedCaseStripped() {
        assertEquals("https://example.com/index.js",
            CatNodeSource.jsUrlOf("https://example.com/index.js.Md5"))
        assertEquals("https://example.com/index.js?token=1",
            CatNodeSource.jsUrlOf("https://example.com/index.js.MD5?token=1"))
    }

    @Test fun md5BodyWithBomAccepted() {
        val bundle = CatNodeSource.bundleOf("https://example.com/index.js.md5",
            "\uFEFF0123456789abcdef0123456789abcdef  index.js")
        assertEquals("0123456789abcdef0123456789abcdef", bundle?.expectedMd5)
    }
}
