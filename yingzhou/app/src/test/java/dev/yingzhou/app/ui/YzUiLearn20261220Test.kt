package dev.yingzhou.app.ui

import dev.yingzhou.app.ui.library.historyDateGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/** 已发项目 UI 学习落地规则：骨架光带、焦点档、历史日期分组。 */
class YzUiLearn20261220Test {
    @Test fun skeletonShimmerStopsOnReducedMotion() {
        assertTrue(yzSkeletonShimmerAllowed(reducedMotion = false))
        assertFalse(yzSkeletonShimmerAllowed(reducedMotion = true))
    }

    @Test fun skeletonSweepStartsAndEndsOffBlock() {
        assertEquals(-1f, yzSkeletonSweep(0f), 0.001f)
        assertEquals(2f, yzSkeletonSweep(1f), 0.001f)
        // 越界进度钳制，不把光带甩出预期范围。
        assertEquals(-1f, yzSkeletonSweep(-0.5f), 0.001f)
        assertEquals(2f, yzSkeletonSweep(1.5f), 0.001f)
    }

    @Test fun focusScaleIsSubtleFloatNotJump() {
        assertTrue(YZ_FOCUS_SCALE > 1f)
        assertTrue(YZ_FOCUS_SCALE <= 1.05f)
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test fun historyGroupsByNaturalDay() {
        val now = at(2026, 12, 20, 22)
        assertEquals("今天", historyDateGroup(at(2026, 12, 20, 1), now))
        assertEquals("昨天", historyDateGroup(at(2026, 12, 19, 23), now))
        assertEquals("本周", historyDateGroup(at(2026, 12, 16), now))
        assertEquals("本月", historyDateGroup(at(2026, 12, 1), now))
        assertEquals("更早", historyDateGroup(at(2026, 10, 1), now))
        // 旧数据无时间戳/未来时间不编造日期。
        assertEquals("更早", historyDateGroup(0L, now))
        assertEquals("更早", historyDateGroup(now + 86_400_000L, now))
    }
}
