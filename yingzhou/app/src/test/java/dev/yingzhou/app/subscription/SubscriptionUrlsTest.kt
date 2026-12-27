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

    @Test fun cleanInputExtractsUrlFromProse() {
        assertEquals("https://pan.meil.wang/f/bzds1/meijia.json",
            SubscriptionUrls.cleanInput("接口地址：https://pan.meil.wang/f/bzds1/meijia.json 好用记得收藏"))
        assertEquals("https://pan.meil.wang/f/9rqtX/meilansese1.json",
            SubscriptionUrls.cleanInput("【新接口】\nhttps://pan.meil.wang/f/9rqtX/meilansese1.json。"))
    }

    @Test fun cleanInputFixesFullwidthZeroWidthAndQuotes() {
        assertEquals("https://pan.meil.wang/f/bzds1/meijia.json",
            SubscriptionUrls.cleanInput("ｈｔｔｐｓ：／／pan.meil.wang/f/bzds1/meijia.json"))
        assertEquals("https://pan.meil.wang/f/bzds1/meijia.json",
            SubscriptionUrls.cleanInput(" \"https://pan.meil.wang/f/bzds1/\u200Bmeijia.json\"\n"))
        assertEquals("https://pan.meil.wang/f/bzds1/meijia.json",
            SubscriptionUrls.cleanInput("https://pan.meil.wang/f/bzds1/\nmeijia.json"))
    }

    @Test fun cleanInputAddsSchemeForBareHost() {
        assertEquals("https://pan.meil.wang/f/bzds1/meijia.json",
            SubscriptionUrls.cleanInput("pan.meil.wang/f/bzds1/meijia.json"))
        assertEquals("https://example.com:8080/a.json?x=1",
            SubscriptionUrls.cleanInput("example.com:8080/a.json?x=1"))
        // 洗不出的原样返回，交给校验报错，不乱补。
        assertEquals("不是地址", SubscriptionUrls.cleanInput("不是地址"))
        assertEquals("https://example.com/a.json",
            SubscriptionUrls.cleanInput("https://example.com/a.json"))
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

    @Test fun bracketQueryAndUnderscoreHostAccepted() {
        // ?a[]=1 此前 normalize 后 URI() 抛错被判无效；下划线主机 URI.host
        // 为 null 此前被拒，OkHttp 实际能连。
        assertEquals("https://example.com/api.json?a%5B%5D=1",
            SubscriptionUrls.normalize("https://example.com/api.json?a[]=1"))
        assertTrue(SubscriptionUrls.isHttp("https://example.com/api.json?a[]=1"))
        assertTrue(SubscriptionUrls.isHttp("http://my_host.local:8080/config.json"))
        assertFalse(SubscriptionUrls.isHttp("https://:8080/config.json"))
    }

    @Test fun bareHostWithCredentialsAndChinese() {
        assertEquals("https://user:pass@中文.com/index.js.md5",
            SubscriptionUrls.cleanInput("user:pass@中文.com/index.js.md5"))
        // userinfo 里的 @ 编码后拆凭据不截断密码。
        val normalized = SubscriptionUrls.normalize("http://user:p@ss@中文.com/index.js.md5")
        assertEquals("http://xn--fiq228c.com/index.js.md5",
            CatNodeSource.splitUserInfo(normalized!!).first)
        assertEquals("user:p%40ss", CatNodeSource.splitUserInfo(normalized).second)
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

    @Test fun emptyPortAndBareLocalHostsAccepted() {
        // 配置生成器的空端口 https://host:/path 按无端口处理。
        assertEquals("https://example.com/config.json",
            SubscriptionUrls.normalize("https://example.com:/config.json"))
        assertTrue(SubscriptionUrls.isHttp("https://example.com:/config.json"))
        // 裸 localhost/下划线主机丢 scheme 也能导入（局域网接口）。
        assertEquals("https://localhost:8080/config.json",
            SubscriptionUrls.cleanInput("localhost:8080/config.json"))
        assertEquals("https://my_host.example.com/config.json",
            SubscriptionUrls.cleanInput("my_host.example.com/config.json"))
        // 普通单词不误认成地址。
        assertEquals("hello", SubscriptionUrls.cleanInput("hello"))
    }
}
