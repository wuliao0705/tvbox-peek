package dev.yingzhou.app.gapfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化27-C：弱网判定文案 + Retry-After 解析。本地无 Java 未运行。 */
class WeakNetworkRetryTest {

    @Test fun noticePriorityAndUnknown() {
        val r = WeakNetworkRules
        assertEquals(WeakNetworkRules.Notice.OFFLINE, r.notice(true, true, false, 100))
        assertEquals(WeakNetworkRules.Notice.CAPTIVE_PORTAL, r.notice(false, true, false, 9000))
        assertEquals(WeakNetworkRules.Notice.UNVALIDATED, r.notice(false, false, false, 9000))
        assertEquals(WeakNetworkRules.Notice.WEAK, r.notice(false, false, true, 800))
        assertNull(r.notice(false, false, true, 20000))
        assertNull(r.notice(false, false, true, 0))
        assertNull(r.notice(true, false, false, 0, known = false))
    }

    @Test fun bannerTextsAreSpecific() {
        assertTrue(WeakNetworkRules.bannerText(
            WeakNetworkRules.Notice.CAPTIVE_PORTAL).contains("浏览器"))
        assertTrue(WeakNetworkRules.bannerText(
            WeakNetworkRules.Notice.WEAK, 800).contains("0.8 Mbps"))
        assertTrue(WeakNetworkRules.bannerText(
            WeakNetworkRules.Notice.UNVALIDATED).contains("重试"))
    }

    @Test fun retryAfterSecondsAndDate() {
        assertEquals(5000L, RetryPolicy.parseRetryAfterMs("5", 0))
        assertEquals(RetryPolicy.MAX_DELAY_MS,
            RetryPolicy.parseRetryAfterMs("9999", 0))
        assertEquals(0L, RetryPolicy.parseRetryAfterMs("garbage", 0))
        assertEquals(0L, RetryPolicy.parseRetryAfterMs(null, 0))
        // Wed, 21 Oct 2015 07:28:00 GMT = 1445412480000
        assertEquals(10000L, RetryPolicy.parseRetryAfterMs(
            "Wed, 21 Oct 2015 07:28:00 GMT", 1445412470000L))
        assertEquals(0L, RetryPolicy.parseRetryAfterMs(
            "Wed, 21 Oct 2015 07:28:00 GMT", 1445412490000L))
        // 5xx 也尊重 Retry-After。
        val decision = RetryPolicy.decide(
            RetryPolicy.Failure.HTTP_5XX, attempt = 1, retryAfterMs = 3000)
        assertTrue(decision.retry)
        assertEquals(3000L, decision.delayMs)
    }
}
