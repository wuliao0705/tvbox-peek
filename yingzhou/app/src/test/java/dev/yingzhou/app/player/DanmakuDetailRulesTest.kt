package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuDetailRulesTest {
    private fun item(t: Long, text: String) = DanmakuDetailRules.Item(t, text)

    @Test fun samplePerSecond() {
        val items = (0 until 10).map { item(it * 100L, "t$it") }
        assertEquals(3, DanmakuDetailRules.samplePerSecond(items, 3).size)
        assertEquals(10, DanmakuDetailRules.samplePerSecond(items, 20).size)
    }
    @Test fun mergeSpam() {
        val out = DanmakuDetailRules.mergeSpam(listOf(item(0, "666"), item(1_000, "666"), item(9_000, "666")))
        assertEquals(2, out.size); assertEquals(2, out[0].second)
    }
    @Test fun heatLevel() {
        assertEquals(0, DanmakuDetailRules.heatLevel(0))
        assertEquals(1, DanmakuDetailRules.heatLevel(5))
        assertEquals(3, DanmakuDetailRules.heatLevel(50))
    }
    @Test fun adaptiveCap() {
        assertEquals(12, DanmakuDetailRules.adaptiveMaxPerSecond(360, 100))
        assertEquals(10, DanmakuDetailRules.adaptiveMaxPerSecond(1200, 10))
    }
    @Test fun normalize() {
        assertEquals("hello world", DanmakuDetailRules.normalizeText("  Hello　World "))
    }
    @Test fun safePattern() {
        assertTrue(DanmakuDetailRules.isSafePattern("剧透|前方高能"))
        assertFalse(DanmakuDetailRules.isSafePattern("(a+)+$"))
        assertFalse(DanmakuDetailRules.isSafePattern("x".repeat(300)))
        assertFalse(DanmakuDetailRules.isSafePattern("["))
    }
    @Test fun colorAllowed() {
        assertTrue(DanmakuDetailRules.colorAllowed(-1, setOf(0xFF0000)))
        assertTrue(DanmakuDetailRules.colorAllowed(123, emptySet()))
        assertFalse(DanmakuDetailRules.colorAllowed(123, setOf(456)))
    }
    @Test fun laneCount() {
        assertEquals(10, DanmakuDetailRules.laneCount(280, 20f, 8f))
        assertEquals(1, DanmakuDetailRules.laneCount(0, 20f))
    }
    @Test fun scrollDuration() {
        assertTrue(DanmakuDetailRules.scrollDurationMs(50) < DanmakuDetailRules.scrollDurationMs(2))
        assertTrue(DanmakuDetailRules.scrollDurationMs(100) >= 4_000L)
    }
    @Test fun fixedDuration() {
        assertEquals(3_000L, DanmakuDetailRules.fixedDurationMs(0))
        assertEquals(8_000L, DanmakuDetailRules.fixedDurationMs(100))
    }
    @Test fun clampOpacity() {
        assertEquals(0.3f, DanmakuDetailRules.clampOpacity(0.05f), 0.001f)
        assertEquals(0.9f, DanmakuDetailRules.clampOpacity(Float.NaN), 0.001f)
    }
    @Test fun safeArea() {
        assertEquals(120, DanmakuDetailRules.safeAreaBottomPx(true, 120))
        assertEquals(0, DanmakuDetailRules.safeAreaBottomPx(false, 120))
    }
    @Test fun clampOffset() {
        assertEquals(1_500L, DanmakuDetailRules.clampOffsetMs(1_300))
        assertEquals(-30_000L, DanmakuDetailRules.clampOffsetMs(-99_000))
    }
    @Test fun clockFreeze() {
        assertEquals(5_000L, DanmakuDetailRules.danmakuClockMs(9_000, 2f, playing = false, frozenMs = 5_000))
        assertEquals(9_000L, DanmakuDetailRules.danmakuClockMs(9_000, 2f, playing = true, frozenMs = 5_000))
    }
    @Test fun seekWindow() {
        assertEquals(0L, DanmakuDetailRules.seekWindowStartMs(300))
        assertEquals(9_500L, DanmakuDetailRules.seekWindowStartMs(10_000))
    }
    @Test fun mergeSourcesDedupes() {
        val out = DanmakuDetailRules.mergeSources(
            listOf(listOf(item(1_000, "好")), listOf(item(1_500, "好"), item(2_000, "棒"))),
        )
        assertEquals(2, out.size)
    }
    @Test fun sourceScore() {
        assertEquals(-100, DanmakuDetailRules.sourceScore(0, 600))
        assertEquals(100, DanmakuDetailRules.sourceScore(500, 600))
        assertEquals(10, DanmakuDetailRules.sourceScore(100_000, 600))
    }
    @Test fun emptyHint() {
        assertTrue(DanmakuDetailRules.emptyHint(matched = false, loadFailed = true).contains("失败"))
        assertTrue(DanmakuDetailRules.emptyHint(matched = false, loadFailed = false).contains("手动"))
        assertTrue(DanmakuDetailRules.emptyHint(matched = true, loadFailed = false).contains("没有弹幕"))
    }
    @Test fun canSend() {
        assertTrue(DanmakuDetailRules.canSend(0, 1_000))
        assertFalse(DanmakuDetailRules.canSend(1_000, 2_000))
        assertTrue(DanmakuDetailRules.canSend(1_000, 5_000))
    }
    @Test fun cleanSend() {
        assertEquals("hello", DanmakuDetailRules.cleanSendText("  Hello  "))
        assertEquals(100, DanmakuDetailRules.cleanSendText("x".repeat(200)).length)
    }
    @Test fun isOwn() {
        assertTrue(DanmakuDetailRules.isOwn(item(5_000, "我发的"), "我发的", 4_000))
        assertFalse(DanmakuDetailRules.isOwn(item(50_000, "我发的"), "我发的", 4_000))
    }
    @Test fun frameDrop() {
        assertTrue(DanmakuDetailRules.shouldDropForFrame(120))
        assertFalse(DanmakuDetailRules.shouldDropForFrame(10))
    }
    @Test fun truncateKeepsSurrogate() {
        assertEquals("abc…", DanmakuDetailRules.truncateText("abcdef", 3))
        val emoji = "a\uD83D\uDE00b"
        assertEquals("a…", DanmakuDetailRules.truncateText(emoji, 2))
        assertEquals("短", DanmakuDetailRules.truncateText("短", 60))
    }
    @Test fun sanitizeTimeline() {
        val out = DanmakuDetailRules.sanitizeTimeline(listOf(item(5_000, "b"), item(-100, "a")))
        assertEquals(listOf(0L, 5_000L), out.map { it.timeMs })
    }
    @Test fun modeVisible() {
        assertTrue(DanmakuDetailRules.modeVisible(1, true, false, false))
        assertFalse(DanmakuDetailRules.modeVisible(5, true, false, false))
        assertTrue(DanmakuDetailRules.modeVisible(4, false, false, true))
    }
    @Test fun matchScore() {
        assertEquals(100, DanmakuDetailRules.matchScore(3, 3, titleSimilar = true))
        assertEquals(-30, DanmakuDetailRules.matchScore(3, 4, titleSimilar = true))
    }
    @Test fun clampTextSp() {
        assertEquals(12f, DanmakuDetailRules.clampTextSp(6f), 0.001f)
        assertEquals(18f, DanmakuDetailRules.clampTextSp(Float.NaN), 0.001f)
    }
}
