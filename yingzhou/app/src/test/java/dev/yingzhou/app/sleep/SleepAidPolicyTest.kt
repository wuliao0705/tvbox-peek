package dev.yingzhou.app.sleep

import org.junit.Assert.*
import org.junit.Test

class SleepAidPolicyTest {
    @Test fun fadeCurveAndStop() {
        val plan = SleepAidPolicy.plan(30, fadeMinutes = 5)
        assertEquals(1f, SleepAidPolicy.volumeAt(plan, 0), 0.001f)
        assertEquals(0.5f, SleepAidPolicy.volumeAt(plan, 27 * 60_000L + 30_000L), 0.01f)
        assertEquals(0f, SleepAidPolicy.volumeAt(plan, plan.totalMs), 0.001f)
        assertTrue(SleepAidPolicy.shouldStop(plan, plan.totalMs))
        assertFalse(SleepAidPolicy.shouldStop(plan, plan.totalMs - 1))
    }

    @Test fun planClamps() {
        val plan = SleepAidPolicy.plan(9999, fadeMinutes = 9999)
        assertEquals(720, plan.totalMinutes)
        assertEquals(720, plan.fadeMinutes)
    }
}
