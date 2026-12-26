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

    @Test fun mirrorUrlsKstoreAndJsdelivr() {
        assertEquals(listOf("https://9280.kstore.vip/cat/index.js.md5",
            "https://9280.kstore.space/cat/index.js.md5"),
            CatNodeSource.mirrorUrls("https://9280.kstore.vip/cat/index.js.md5"))
        val raw = CatNodeSource.mirrorUrls(
            "https://raw.githubusercontent.com/Darklessing/catvod/refs/heads/main/xuenai/index.js.md5")
        assertTrue("https://cdn.jsdelivr.net/gh/Darklessing/catvod@main/xuenai/index.js.md5" in raw)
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

    @Test fun splitUserInfoEdgeCases() {
        // 密码含未编码 @：以最后一个 @ 为界，host 不被截断。
        assertEquals("http://example.com/index.js" to "user:p@ss",
            CatNodeSource.splitUserInfo("http://user:p@ss@example.com/index.js"))
        // 只有用户名（token@host）也算凭据。
        assertEquals("https://example.com/index.js" to "token123",
            CatNodeSource.splitUserInfo("https://token123@example.com/index.js"))
        // 查询串里的 @ 不是凭据分隔符。
        assertEquals("https://example.com:8080/api?mail=a@b" to "",
            CatNodeSource.splitUserInfo("https://example.com:8080/api?mail=a@b"))
        assertEquals("https://example.com?x=a@b" to "",
            CatNodeSource.splitUserInfo("https://example.com?x=a@b"))
    }

    @Test fun basicAuthHeaderDecodesPercentAndKeepsPlus() {
        fun b64(s: String) = java.util.Base64.getEncoder().encodeToString(s.toByteArray())
        // %E4%B8%AD = 中；+ 是字面加号不是空格。
        assertEquals("Basic " + b64("user:中+pass"),
            CatNodeSource.basicAuthHeader("user:%E4%B8%AD+pass"))
        assertEquals("Basic " + b64("token123:"),
            CatNodeSource.basicAuthHeader("token123"))
        assertEquals("", CatNodeSource.basicAuthHeader(""))
    }

    @Test fun mirrorUrlsNeverLeakCredentialsToProxies() {
        val mirrors = CatNodeSource.mirrorUrls(
            "https://user:pass@raw.githubusercontent.com/a/b/main/index.js")
        assertTrue(mirrors.first().contains("user:pass@"))
        assertTrue(mirrors.drop(1).none { it.contains("user:pass") })
        // kstore 双域名同服务，凭据保留；路径里的同名字符串不被误换。
        assertEquals(listOf("https://user:pass@9280.kstore.vip/cat/index.js",
            "https://user:pass@9280.kstore.space/cat/index.js"),
            CatNodeSource.mirrorUrls("https://user:pass@9280.kstore.vip/cat/index.js"))
        assertEquals(listOf("https://example.com/.kstore.vip/index.js"),
            CatNodeSource.mirrorUrls("https://example.com/.kstore.vip/index.js"))
        // www/gist 等 github 系域名也走镜像。
        assertTrue(CatNodeSource.mirrorUrls(
            "https://gist.githubusercontent.com/a/1/raw/index.js").size > 1)
    }

    @Test fun configJsUrlKeepsQueryAndCase() {
        assertEquals("https://example.com/cat/index.config.js?token=1",
            CatNodeSource.configJsUrl("https://example.com/cat/index.js?token=1"))
        assertEquals("https://example.com/cat/index.config.js",
            CatNodeSource.configJsUrl("https://example.com/cat/INDEX.JS"))
        assertEquals("", CatNodeSource.configJsUrl("https://example.com/cat/bundle.js"))
    }

    @Test fun expandedDocumentKeepsAbsoluteApi() {
        val catalog = CatNodeSource.catalogSites(JSONObject(
            """{"sites":[{"key":"a","api":"https://remote.example.com/spider/a/3"}]}"""))
        val doc = CatNodeSource.expandedDocument(
            "http://127.0.0.1:10723", "https://example.com/index.js", "", catalog)
        assertEquals("https://remote.example.com/spider/a/3",
            doc.getJSONArray("sites").getJSONObject(0).getString("api"))
    }

    @Test fun md5BodyWithBomAccepted() {
        val bundle = CatNodeSource.bundleOf("https://example.com/index.js.md5",
            "\uFEFF0123456789abcdef0123456789abcdef  index.js")
        assertEquals("0123456789abcdef0123456789abcdef", bundle?.expectedMd5)
    }

    @Test fun jsUrlOfIgnoresFragmentQuery() {
        // 碎片里的 ?x 不是签名查询，不能拼回下载地址。
        assertEquals("https://example.com/cat/index.js",
            CatNodeSource.jsUrlOf("https://example.com/cat/index.js.md5#说明?x=1"))
        assertEquals("https://example.com/cat/index.js?token=abc",
            CatNodeSource.jsUrlOf("https://example.com/cat/index.js.md5?token=abc#说明"))
        assertEquals("https://example.com/cat/index.config.js",
            CatNodeSource.configJsUrl("https://example.com/cat/index.js#说明?x=1"))
    }

    @Test fun catalogKeepsSameSpiderDifferentExt() {
        // 同一 spider key 不同 ext 是两个真站，去重不能吞掉。
        val catalog = CatNodeSource.catalogSites(JSONObject(
            """{"sites":[
                {"key":"pan","name":"网盘A","type":3,"api":"/spider/pan/3","ext":"{\"a\":1}"},
                {"key":"pan","name":"网盘B","type":3,"api":"/spider/pan/3","ext":"{\"b\":2}"},
                {"key":"pan","name":"网盘A","type":3,"api":"/spider/pan/3","ext":"{\"a\":1}"}]}"""))
        assertEquals(2, catalog.size)
    }

    @Test fun jsdelivrMirrorStripsSignedQueryAndNeedsFilePath() {
        val mirrors = CatNodeSource.mirrorUrls(
            "https://raw.githubusercontent.com/a/b/refs/heads/main/cat/index.js?token=secret")
        assertTrue("https://cdn.jsdelivr.net/gh/a/b@main/cat/index.js" in mirrors)
        assertTrue(mirrors.none { it.contains("cdn.jsdelivr.net") && it.contains("secret") })
        // refs/heads 残缺路径（无文件）不拼 jsDelivr 目录地址。
        val incomplete = CatNodeSource.mirrorUrls(
            "https://raw.githubusercontent.com/a/b/refs/heads/main")
        assertTrue(incomplete.none { it.contains("cdn.jsdelivr.net") })
    }
}
