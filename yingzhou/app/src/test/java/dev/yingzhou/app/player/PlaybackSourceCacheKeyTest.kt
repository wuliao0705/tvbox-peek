package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 优化23：取址缓存键带配置指纹——接口更新/凭据变化后不命中旧直链，
 * 同配置同集键稳定（预载与点播同口径才能命中）。
 */
class PlaybackSourceCacheKeyTest {

    private fun key(
        extend: String = "",
        api: String = "https://example.com/api",
        headers: Map<String, String> = emptyMap(),
    ) = PlaybackSource.resolveCacheKey("site1", "T4", "线路1", "token1", extend, api, headers)

    @Test
    fun sameConfigSameKey() {
        assertEquals(key(), key())
        assertEquals(
            key(headers = mapOf("A" to "1", "B" to "2")),
            key(headers = mapOf("B" to "2", "A" to "1")),
        )
    }

    @Test
    fun configChangeChangesKey() {
        assertNotEquals(key(), key(extend = "{\"token\":\"new\"}"))
        assertNotEquals(key(), key(api = "https://example.com/api2"))
        assertNotEquals(key(), key(headers = mapOf("Referer" to "https://x/")))
    }

    @Test
    fun extendPlaintextNotInKey() {
        val secret = "super-secret-credential-value"
        assertFalse(key(extend = secret).contains(secret))
    }

    @Test
    fun laneCountLimitsAllocatorScan() {
        // 轨道表 16 条但只启用前 2 条：第 3 条空轨不得被选中。
        val flights = MutableList<DanmakuTrackAllocator.Flight?>(16) { null }
        flights[0] = DanmakuTrackAllocator.Flight(0L, 100f)
        flights[1] = DanmakuTrackAllocator.Flight(0L, 100f)
        val lane = DanmakuTrackAllocator.chooseLane(
            flights, nowMs = 100L, widthPx = 100f,
            screenWidthPx = 1000f, lifespanMs = 8000L, laneCount = 2,
        )
        assertEquals(-1, lane)
        // 不限轨数时能选到后面的空轨。
        val anyLane = DanmakuTrackAllocator.chooseLane(
            flights, nowMs = 100L, widthPx = 100f,
            screenWidthPx = 1000f, lifespanMs = 8000L,
        )
        assertEquals(2, anyLane)
    }
}
