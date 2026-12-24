package dev.yingzhou.app.data

import org.junit.Assert.*
import org.junit.Test

/** 线路D：线路取址健康落库的纯逻辑部分（prefs 读写需真机/构建环境）。 */
class LineHealthStoreTest {

    @Test fun shrunkSuccessRatePriorAlignsNeutral() {
        assertNull(LineHealthStore.shrunkSuccessRate(0, 0))
        assertEquals(0.775, LineHealthStore.shrunkSuccessRate(1, 1)!!, 1e-9)
        assertEquals(0.525, LineHealthStore.shrunkSuccessRate(0, 1)!!, 1e-9)
        assertTrue(LineHealthStore.shrunkSuccessRate(9, 10)!! > 0.85)
    }

    @Test fun keyStableScopedAndHashed() {
        val key = LineHealthStore.key("siteA", "夸克")
        assertEquals(key, LineHealthStore.key("siteA", "夸克"))
        assertNotEquals(key, LineHealthStore.key("siteB", "夸克"))
        assertFalse(key.contains("夸克"))
    }

    @Test fun encodeDecodeRoundTripAndGarbage() {
        val sample = LineHealthStore.Sample(
            attempts = 5, successes = 4, failures = 1,
            lastOkMs = 100L, lastFailMs = 90L, updatedMs = 100L,
        )
        assertEquals(sample, LineHealthStore.decode(LineHealthStore.encode(sample)))
        assertNull(LineHealthStore.decode("not json"))
        assertNull(LineHealthStore.decode(null))
        assertNull(LineHealthStore.decode(""))
    }

    @Test fun sampleToLineHealthExpiresAfterWindow() {
        val now = LineHealthStore.WINDOW_MS + 10_000L
        val stale = LineHealthStore.Sample(
            attempts = 3, successes = 0, failures = 3,
            lastFailMs = 5_000L, updatedMs = 5_000L,
        ).toLineHealth(now)
        assertNull(stale.successRate)
        assertEquals(0L, stale.lastFailedAtMs)

        val fresh = LineHealthStore.Sample(
            attempts = 3, successes = 3, failures = 0,
            lastOkMs = now, updatedMs = now,
        ).toLineHealth(now)
        assertNotNull(fresh.successRate)
    }

    @Test fun keysToPruneOldestFirst() {
        val stamps = mapOf("a" to 3L, "b" to 1L, "c" to 2L)
        assertEquals(listOf("b"), LineHealthStore.keysToPrune(stamps, keep = 2))
        assertTrue(LineHealthStore.keysToPrune(stamps, keep = 3).isEmpty())
    }
}
