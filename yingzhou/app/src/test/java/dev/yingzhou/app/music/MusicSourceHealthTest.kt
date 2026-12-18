package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicSourceHealthTest {
    @Test fun labelStates() {
        assertEquals("未检测", MusicSourceHealthRules.label(null))
        assertEquals("可用", MusicSourceHealthRules.label(
            MusicSourceHealth(success = 9, failure = 1)))
        assertEquals("部分可用", MusicSourceHealthRules.label(
            MusicSourceHealth(success = 1, failure = 2, consecutiveFailures = 1)))
        assertEquals("不可用", MusicSourceHealthRules.label(
            MusicSourceHealth(success = 0, failure = 3, consecutiveFailures = 3)))
    }

    @Test fun cooldownExpires() {
        val h = MusicSourceHealth(failure = 3, consecutiveFailures = 3, lastAtMs = 1000)
        assertTrue(MusicSourceHealthRules.isCooledDown(h, 2000))
        assertFalse(MusicSourceHealthRules.isCooledDown(
            h, 1000 + MusicSourceHealthRules.COOLDOWN_MS + 1))
    }

    @Test fun recordResetsStreakOnSuccess() {
        var h: MusicSourceHealth? = null
        repeat(3) { h = MusicSourceHealthRules.record(h, false, "x", it.toLong()) }
        assertEquals(3, h!!.consecutiveFailures)
        h = MusicSourceHealthRules.record(h, true, "", 10)
        assertEquals(0, h!!.consecutiveFailures)
        assertEquals(1, h!!.success)
    }
}
