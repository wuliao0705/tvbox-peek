package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SSLHandshakeException

/** Archive 可见层 + 爱丽丝 TLS 降级纯规则单测。 */
class ArchiveVisibleTlsRulesTest {

    @Test
    fun `书源状态点文案与色调`() {
        assertEquals(SourceStatus.ENABLED_EXPLORE_ON, sourceStatus(true, true, true))
        assertEquals(SourceStatus.ENABLED_EXPLORE_OFF, sourceStatus(true, true, false))
        assertEquals(SourceStatus.ENABLED_NO_EXPLORE, sourceStatus(true, false, true))
        assertEquals(SourceStatus.DISABLED, sourceStatus(false, true, true))
        assertEquals(SourceDotTone.ON, sourceDotTone(SourceStatus.ENABLED_EXPLORE_ON))
        assertEquals(SourceDotTone.WARN, sourceDotTone(SourceStatus.DISABLED))
        assertEquals(SourceDotTone.MUTED, sourceDotTone(SourceStatus.ENABLED_NO_EXPLORE))
        assertTrue(SourceStatus.ENABLED_EXPLORE_ON.label.contains("发现开"))
    }

    @Test
    fun `榜单序号与大卡封面尺寸`() {
        assertEquals("1", rankBadgeLabel(0))
        assertEquals("99", rankBadgeLabel(98))
        assertEquals("99+", rankBadgeLabel(150))
        assertEquals("", rankBadgeLabel(-1))
        assertEquals(96 to 128, discoveryCoverSizeDp(1f))
        assertEquals(84 to 112, discoveryCoverSizeDp(1.5f))
    }

    @Test
    fun `继续阅读只认读过的最近一本`() {
        data class Book(val name: String, val lastReadAt: Long)
        val books = listOf(Book("新加入", 0), Book("旧书", 100), Book("在读", 300))
        assertEquals("在读", continueReadingCandidate(books) { it.lastReadAt }?.name)
        assertNull(continueReadingCandidate(listOf(Book("没读过", 0))) { it.lastReadAt })
    }

    @Test
    fun `爱丽丝双域名互备保路径查询`() {
        assertEquals("https://www.alicesw.com/read/20869149?x=1",
            ReaderTlsFallbackRules.alternateHostUrl("https://alicesw6.homes/read/20869149?x=1"))
        assertEquals("https://alicesw6.homes/books/117871",
            ReaderTlsFallbackRules.alternateHostUrl("https://www.alicesw.com/books/117871"))
        assertNull(ReaderTlsFallbackRules.alternateHostUrl("https://example.com/read/1"))
        assertNull(ReaderTlsFallbackRules.alternateHostUrl("http://alicesw6.homes/read/1"))
        assertNull(ReaderTlsFallbackRules.alternateHostUrl("not a url"))
        assertEquals(2, ReaderTlsFallbackRules.plan("https://alicesw6.homes/").size)
        assertEquals(1, ReaderTlsFallbackRules.plan("https://example.com/").size)
    }

    @Test
    fun `TLS失败判定与重试资格`() {
        val handshake = SSLHandshakeException("handshake failure")
        assertTrue(ReaderTlsFallbackRules.isTlsFailure(handshake))
        assertTrue(ReaderTlsFallbackRules.isTlsFailure(RuntimeException("wrap", handshake)))
        assertFalse(ReaderTlsFallbackRules.isTlsFailure(java.io.IOException("HTTP 404")))
        // 握手失败请求未发出，POST 登录也可降级重试；普通失败只重试幂等方法。
        assertTrue(ReaderTlsFallbackRules.canRetry("POST", handshake))
        assertTrue(ReaderTlsFallbackRules.canRetry("GET", java.io.IOException("reset")))
        assertFalse(ReaderTlsFallbackRules.canRetry("POST", java.io.IOException("reset")))
    }
}
