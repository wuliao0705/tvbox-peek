package dev.yingzhou.app.data

import dev.yingzhou.app.player.PlaybackChainRules
import dev.yingzhou.app.reader.ComicPageIndexer
import dev.yingzhou.app.recommendation.TmdbEndpoints
import dev.yingzhou.app.ui.live.LiveRules
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * 优化56-路B 重复合并：锁定合并后共用口径与合并前逐字等价，
 * 含旧入口包装（PlaybackChainRules/ComicPageIndexer/LiveRules）不改行为。
 */
class Dedup56SharedRulesTest {

    @Test fun isHttpUrlStrict() {
        assertTrue(UrlCodec.isHttpUrl("https://example.com/x?y=1"))
        assertTrue(UrlCodec.isHttpUrl("http://a"))
        assertFalse(UrlCodec.isHttpUrl("ftp://example.com/x"))
        assertFalse(UrlCodec.isHttpUrl("example.com/x"))
        assertFalse(UrlCodec.isHttpUrl("https://exa mple.com/x"))
        assertFalse(UrlCodec.isHttpUrl("https:///path"))
        assertFalse(UrlCodec.isHttpUrl(""))
        assertFalse(UrlCodec.isHttpUrl("https://example.com/中文"))
    }

    @Test fun percentDecodeKeepsPlusAndBadEscapes() {
        assertEquals("中文", UrlCodec.percentDecode("%E4%B8%AD%E6%96%87"))
        assertEquals("a+b", UrlCodec.percentDecode("a+b"))
        assertEquals("%zz", UrlCodec.percentDecode("%zz"))
        assertEquals("%2", UrlCodec.percentDecode("%2"))
        assertEquals("/", UrlCodec.percentDecode("%2F"))
        assertEquals("100%", UrlCodec.percentDecode("100%"))
        assertEquals("AB", UrlCodec.percentDecode("%41B"))
        assertEquals("", UrlCodec.percentDecode(""))
        assertEquals("plain", UrlCodec.percentDecode("plain"))
        // 旧入口包装与共用口径一致
        assertEquals(UrlCodec.percentDecode("%E4%B8%AD+"),
            PlaybackChainRules.percentDecode("%E4%B8%AD+"))
    }

    @Test fun naturalOrderNumericSegments() {
        assertTrue(NaturalOrder.compare("a2", "a10") < 0)
        assertTrue(NaturalOrder.compare("a10", "a2") > 0)
        assertEquals(0, NaturalOrder.compare("CCTV-1", "cctv-1"))
        assertEquals(0, NaturalOrder.compare("p02", "p2"))
        assertTrue(NaturalOrder.compare("", "a") < 0)
        assertTrue(NaturalOrder.compare("a", "a1") < 0)
        assertTrue(NaturalOrder.compare("x99999999999999999999", "x2") > 0)
        assertEquals(listOf("CCTV-1", "CCTV-2", "CCTV-10"),
            listOf("CCTV-10", "CCTV-2", "CCTV-1")
                .sortedWith { a, b -> NaturalOrder.compare(a, b) })
        // 旧入口包装与共用口径一致
        assertEquals(NaturalOrder.compare("page2", "page10"),
            ComicPageIndexer.compareNatural("page2", "page10"))
        assertEquals(NaturalOrder.compare("CCTV-2", "CCTV-10"),
            LiveRules.naturalCompare("CCTV-2", "CCTV-10"))
    }

    @Test fun sha256HexKnownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            HashHex.sha256Hex(""))
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            HashHex.sha256Hex("abc"))
        // 缓存文件名/存档键依赖全长小写 hex 与分隔符口径
        val key = HashHex.sha256Hex("src\u0000book")
        assertEquals(64, key.length)
        assertTrue(key.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test fun readBytesLimitedBoundaries() {
        assertArrayEquals(byteArrayOf(1, 2, 3),
            ByteArrayInputStream(byteArrayOf(1, 2, 3)).readBytesLimited(3))
        assertArrayEquals(ByteArray(0),
            ByteArrayInputStream(ByteArray(0)).readBytesLimited(0))
        try {
            ByteArrayInputStream(ByteArray(10)).readBytesLimited(4, "EPUB 单个文件过大")
            fail("over limit must throw")
        } catch (e: IllegalArgumentException) {
            assertEquals("EPUB 单个文件过大", e.message)
        }
        try {
            ByteArrayInputStream(ByteArray(10)).readBytesLimited(4)
            fail("over limit must throw")
        } catch (e: IllegalArgumentException) {
            assertEquals("Failed requirement.", e.message)
        }
    }

    @Test fun tmdbImageUrlGuards() {
        val base = "https://image.tmdb.org/t/p"
        assertEquals("$base/w780/abc.jpg", TmdbEndpoints.imageUrl(base, "/abc.jpg"))
        assertEquals("$base/w342/abc.jpg", TmdbEndpoints.imageUrl(base, "/abc.jpg", "w342"))
        assertEquals("$base/w780/abc.jpg", TmdbEndpoints.imageUrl("$base/", "/abc.jpg"))
        assertEquals("", TmdbEndpoints.imageUrl(base, ""))
        assertEquals("", TmdbEndpoints.imageUrl(base, "abc.jpg"))
        assertEquals("", TmdbEndpoints.imageUrl("http://image.tmdb.org/t/p", "/abc.jpg"))
        assertEquals("", TmdbEndpoints.imageUrl("$base?x=1", "/abc.jpg"))
        assertEquals("", TmdbEndpoints.imageUrl("https://u:p@image.tmdb.org/t/p", "/abc.jpg"))
        assertEquals("", TmdbEndpoints.imageUrl("not a url", "/abc.jpg"))
    }
}
