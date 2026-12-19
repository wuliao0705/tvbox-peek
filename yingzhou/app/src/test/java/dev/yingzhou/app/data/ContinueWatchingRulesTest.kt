package dev.yingzhou.app.data

import org.junit.Assert.*
import org.junit.Test

/** 39 深研影视批：继续观看剩余/看完语义。 */
class ContinueWatchingRulesTest {
    private val hour = 3_600_000L

    @Test fun remainingLabelShowsTimeLeft() {
        assertEquals("还剩 30 分钟", ContinueWatchingRules.remainingLabel(hour / 2, hour))
        // 向上取整：61 秒说 2 分钟，不低估。
        assertEquals("还剩 2 分钟", ContinueWatchingRules.remainingLabel(59_000L, 120_000L))
        assertEquals("还剩不到 1 分钟", ContinueWatchingRules.remainingLabel(30_000L, 60_000L))
        assertEquals("还剩 1 小时 30 分钟", ContinueWatchingRules.remainingLabel(hour / 2, hour * 2))
    }

    @Test fun finishedHidesResume() {
        // 97% 直接看完；90%+剩余≤90 秒（片尾）看完。
        assertTrue(ContinueWatchingRules.isFinished(970L, 1000L))
        assertTrue(ContinueWatchingRules.isFinished(hour - 60_000L, hour))
        assertEquals("已看完", ContinueWatchingRules.remainingLabel(990L, 1000L))
        assertFalse(ContinueWatchingRules.canResume(990L, 1000L))
        assertTrue(ContinueWatchingRules.canResume(hour / 2, hour))
    }

    @Test fun shortVideoNotMisjudgedFinished() {
        // 剩余 80 秒但只看了 20%：占比条件挡住，不误判看完。
        assertFalse(ContinueWatchingRules.isFinished(20_000L, 100_000L))
        assertTrue(ContinueWatchingRules.canResume(20_000L, 100_000L))
    }

    @Test fun unknownDurationNeverFabricates() {
        assertNull(ContinueWatchingRules.remainingLabel(60_000L, 0L))
        assertFalse(ContinueWatchingRules.isFinished(60_000L, 0L))
        assertTrue(ContinueWatchingRules.canResume(60_000L, 0L))
        assertEquals(0f, ContinueWatchingRules.fraction(60_000L, 0L), 0.001f)
        assertNull(ContinueWatchingRules.remainingLabel(0L, hour))
        assertFalse(ContinueWatchingRules.canResume(0L, hour))
    }

    @Test fun fractionClamped() {
        assertEquals(1f, ContinueWatchingRules.fraction(hour * 2, hour), 0.001f)
        assertEquals(0.5f, ContinueWatchingRules.fraction(hour / 2, hour), 0.001f)
    }
}
