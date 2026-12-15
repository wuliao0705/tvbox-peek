package dev.yingzhou.app.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 中文域名/中文路径 URL 规范化单测。无 JDK 环境未实际执行。 */
class SubscriptionUrlsTest {
    @Test fun chineseHostBecomesPunycode() {
        assertEquals("https://xn--fiq228c.com/config.json",
            SubscriptionUrls.normalize("https://中文.com/config.json"))
    }

    @Test fun chinesePathAndQueryEncoded() {
        assertEquals("https://example.com/%E6%8E%A5%E5%8F%A3/%E9%85%8D%E7%BD%AE.json?name=%E4%B8%AD%E6%96%87",
            SubscriptionUrls.normalize("https://example.com/接口/配置.json?name=中文"))
    }

    @Test fun alreadyEncodedKept() {
        val url = "https://example.com/%E6%8E%A5%E5%8F%A3.json"
        assertEquals(url, SubscriptionUrls.normalize(url))
    }

    @Test fun spacesEncodedAndPortKept() {
        assertEquals("http://example.com:8080/a%20b.json",
            SubscriptionUrls.normalize("http://EXAMPLE.com:8080/a b.json"))
    }

    @Test fun invalidRejected() {
        assertNull(SubscriptionUrls.normalize("example.com/config.json"))
        assertNull(SubscriptionUrls.normalize("https:///config.json"))
        assertFalse(SubscriptionUrls.isHttp("ftp://example.com/x"))
        assertTrue(SubscriptionUrls.isHttp("https://中文.com/接口.json"))
    }

    @Test fun resolveChineseRelative() {
        assertEquals("https://xn--fiq228c.com/%E7%AB%99%E7%82%B9/api.json",
            SubscriptionParser.resolve("https://中文.com/配置.json", "站点/api.json"))
    }

    @Test fun parseAcceptsChineseSiteApi() {
        val config = SubscriptionParser.parse("https://中文.com/配置.json",
            """{"sites":[{"key":"a","name":"中文站","type":1,"api":"https://接口.中文.com/api?x=中文"}]}""")
        assertEquals(1, config.sites.size)
        assertTrue(config.sites[0].api.startsWith("https://xn--"))
        assertTrue(config.sites[0].api.contains("%E4%B8%AD%E6%96%87"))
    }

    @Test fun lineSelectionChineseUrls() {
        try {
            SubscriptionParser.parse("https://example.com/cfg.json",
                """{"urls":[{"name":"线路一","url":"https://中文.com/配置.json"}]}""")
            throw AssertionError("应抛多线路选择")
        } catch (e: SubscriptionLineSelection) {
            assertEquals("https://xn--fiq228c.com/%E9%85%8D%E7%BD%AE.json", e.lines[0].url)
        }
    }
}
