package dev.yingzhou.app.recommendation

import org.junit.Assert.*
import org.junit.Test

/** TMDB 设置纯逻辑：代理生效地址、地址规范化、Token 形态、探活文案、开关门控。 */
class TmdbSettingsTest {

    @Test fun `proxy selection resolves effective api and image bases`() {
        val official = DiscoverConfig(token = "t")
        assertEquals(TmdbEndpoints.OFFICIAL_API, official.effectiveApiBase)
        assertEquals(TmdbEndpoints.OFFICIAL_IMAGE, official.effectiveImageBase)

        val proxy1 = official.copy(proxy = TmdbProxy.PROXY1)
        assertEquals("https://api.tmdb.org", proxy1.effectiveApiBase)
        // Proxy 1 只换 API 域名，海报仍走官方图片域名。
        assertEquals(TmdbEndpoints.OFFICIAL_IMAGE, proxy1.effectiveImageBase)

        val proxy2 = official.copy(
            proxy = TmdbProxy.PROXY2,
            proxy2ApiBase = "https://proxy2.example/tmdb",
            proxy2ImageBase = "https://proxy2.example/t/p",
        )
        assertEquals("https://proxy2.example/tmdb", proxy2.effectiveApiBase)
        assertEquals("https://proxy2.example/t/p", proxy2.effectiveImageBase)

        val custom = official.copy(proxy = TmdbProxy.CUSTOM, customApiBase = "https://mine.example")
        assertEquals("https://mine.example", custom.effectiveApiBase)
        // 自定义海报留空回落官方图片域名。
        assertEquals(TmdbEndpoints.OFFICIAL_IMAGE, custom.effectiveImageBase)

        // 槽位未填不产生空地址（回落已保存/官方，探活与保存校验另行拦截）。
        val emptySlot = official.copy(proxy = TmdbProxy.PROXY2)
        assertTrue(emptySlot.effectiveApiBase.startsWith("https://"))
    }

    @Test fun `normalize base adds https strips version suffix and rejects unsafe`() {
        assertEquals("https://proxy.example/tmdb", TmdbEndpoints.normalizeBase("proxy.example/tmdb/"))
        assertEquals("https://api.themoviedb.org", TmdbEndpoints.normalizeBase("https://api.themoviedb.org/3"))
        assertEquals("https://proxy.example:8443/tmdb", TmdbEndpoints.normalizeBase("https://proxy.example:8443/tmdb/3/"))
        assertNull(TmdbEndpoints.normalizeBase("http://proxy.example"))
        assertNull(TmdbEndpoints.normalizeBase("https://user:pass@proxy.example"))
        assertNull(TmdbEndpoints.normalizeBase("https://proxy.example/?token=x"))
        assertNull(TmdbEndpoints.normalizeBase("https://proxy.example/#frag"))
        assertNull(TmdbEndpoints.normalizeBase("not a host"))
        assertNull(TmdbEndpoints.normalizeBase(""))
        assertEquals(
            TmdbEndpoints.OFFICIAL_IMAGE,
            TmdbEndpoints.normalizeImageBase("https://image.tmdb.org"),
        )
        assertEquals(
            "https://proxy.example/t/p",
            TmdbEndpoints.normalizeImageBase("proxy.example/t/p/"),
        )
    }

    @Test fun `tmdb active requires master switch integration switch and token`() {
        assertTrue(DiscoverConfig(token = "t").tmdbActive)
        assertFalse(DiscoverConfig(token = "").tmdbActive)
        assertFalse(DiscoverConfig(token = "t", tmdbEnabled = false).tmdbActive)
        assertFalse(DiscoverConfig(token = "t", enabled = false).tmdbActive)
    }

    @Test fun `defaults match screenshot switches and style two`() {
        val config = DiscoverConfig()
        assertTrue(config.tmdbEnabled)
        assertTrue(config.inlinePlayer)
        assertTrue(config.sourceMatch)
        assertEquals(TmdbStyle.STYLE2, config.style)
        assertEquals(TmdbProxy.OFFICIAL, config.proxy)
    }

    @Test fun `token kind distinguishes read access token from api key`() {
        assertEquals(TmdbEndpoints.TokenKind.EMPTY, TmdbEndpoints.tokenKind("  "))
        assertEquals(
            TmdbEndpoints.TokenKind.READ_ACCESS_TOKEN,
            TmdbEndpoints.tokenKind("eyJhbGciOiJIUzI1NiJ9.eyJhdWQiOiIxIn0.signature"),
        )
        assertEquals(
            TmdbEndpoints.TokenKind.API_KEY_LIKE,
            TmdbEndpoints.tokenKind("0123456789abcdef0123456789abcdef"),
        )
        assertEquals(TmdbEndpoints.TokenKind.OTHER, TmdbEndpoints.tokenKind("whatever"))
    }

    @Test fun `probe messages cover auth proxy and rate limit`() {
        assertTrue(TmdbEndpoints.probeMessage(200).contains("有效"))
        assertTrue(TmdbEndpoints.probeMessage(401).contains("Read Access Token"))
        assertTrue(TmdbEndpoints.probeMessage(403).contains("403"))
        assertTrue(TmdbEndpoints.probeMessage(429).contains("429"))
        assertTrue(TmdbEndpoints.probeMessage(302).contains("跳转"))
        assertTrue(TmdbEndpoints.probeMessage(500).contains("500"))
    }

    @Test fun `enum parsing falls back to official and style two`() {
        assertEquals(TmdbProxy.PROXY1, TmdbEndpoints.proxyOf("PROXY1"))
        assertEquals(TmdbProxy.OFFICIAL, TmdbEndpoints.proxyOf("bogus"))
        assertEquals(TmdbProxy.OFFICIAL, TmdbEndpoints.proxyOf(null))
        assertEquals(TmdbStyle.STYLE1, TmdbEndpoints.styleOf("STYLE1"))
        assertEquals(TmdbStyle.STYLE2, TmdbEndpoints.styleOf(null))
    }

    @Test fun `detail style defaults to night voyage and cycles for quick switch`() {
        // 优化03：默认保持现版夜航版，未知/旧存档无键回落夜航版。
        assertEquals(DetailStyle.NIGHT_VOYAGE, DiscoverConfig().detailStyle)
        assertEquals(
            DetailStyle.IMMERSIVE, TmdbEndpoints.detailStyleOf("IMMERSIVE"))
        assertEquals(
            DetailStyle.NIGHT_VOYAGE, TmdbEndpoints.detailStyleOf("bogus"))
        assertEquals(
            DetailStyle.NIGHT_VOYAGE, TmdbEndpoints.detailStyleOf(null))
        // 快捷切换轮换：两种互换，预留第三种时自动轮转。
        assertEquals(DetailStyle.IMMERSIVE, DetailStyle.NIGHT_VOYAGE.next())
        assertEquals(DetailStyle.NIGHT_VOYAGE, DetailStyle.IMMERSIVE.next())
        // 与推荐货架样式互不影响。
        val config = DiscoverConfig(detailStyle = DetailStyle.IMMERSIVE)
        assertEquals(TmdbStyle.STYLE2, config.style)
    }
}
