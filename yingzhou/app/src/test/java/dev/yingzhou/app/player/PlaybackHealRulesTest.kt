package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 卡顿自愈分级 + 起播取链预算 + 记住线路可用性（纯逻辑）。 */
class PlaybackHealRulesTest {

    private fun decide(
        stallMs: Long, live: Boolean = false, attempts: Int = 0,
        alternate: Boolean = true, autoSwitch: Boolean = true,
        playWhenReady: Boolean = true, manual: Boolean = false,
        transitioning: Boolean = false,
    ) = StallHealRules.decide(
        stallMs, live, playWhenReady, attempts, alternate, autoSwitch,
        manual, transitioning)

    @Test
    fun stallEscalatesHintThenSwitch() {
        assertEquals(StallHealRules.Action.WAIT, decide(3_000))
        assertEquals(StallHealRules.Action.HINT, decide(8_000))
        assertEquals(StallHealRules.Action.HINT, decide(14_999))
        assertEquals(StallHealRules.Action.SWITCH_LINE, decide(15_000))
        // 直播门槛更早（追边缘）。
        assertEquals(StallHealRules.Action.SWITCH_LINE, decide(10_000, live = true))
        assertEquals(StallHealRules.Action.HINT, decide(9_999, live = true))
    }

    @Test
    fun noAlternateOrAutoSwitchOffRepreparesOnceThenGivesUp() {
        assertEquals(StallHealRules.Action.REPREPARE_SAME,
            decide(20_000, alternate = false))
        assertEquals(StallHealRules.Action.REPREPARE_SAME,
            decide(20_000, autoSwitch = false))
        assertEquals(StallHealRules.Action.GIVE_UP,
            decide(20_000, alternate = false, attempts = 1))
        assertEquals(StallHealRules.Action.GIVE_UP,
            decide(20_000, attempts = StallHealRules.MAX_HEAL_ATTEMPTS))
        // 第二次仍有备选：可再换一条（服务层 tried 集防重复试同线）。
        assertEquals(StallHealRules.Action.SWITCH_LINE, decide(20_000, attempts = 1))
    }

    @Test
    fun pausedManualOrTransitioningNeverHeals() {
        assertEquals(StallHealRules.Action.WAIT, decide(60_000, playWhenReady = false))
        assertEquals(StallHealRules.Action.WAIT, decide(60_000, manual = true))
        assertEquals(StallHealRules.Action.WAIT, decide(60_000, transitioning = true))
    }

    @Test
    fun resolveBudgetShortOnlyWithAlternate() {
        assertEquals(20_000L, StartupBudgetRules.resolveTimeoutMs(
            hasAlternate = true, autoSwitch = true, panLine = false))
        assertEquals(60_000L, StartupBudgetRules.resolveTimeoutMs(
            hasAlternate = false, autoSwitch = true, panLine = false))
        assertEquals(60_000L, StartupBudgetRules.resolveTimeoutMs(
            hasAlternate = true, autoSwitch = false, panLine = false))
        // 网盘线转码慢，给足时间不误杀。
        assertEquals(60_000L, StartupBudgetRules.resolveTimeoutMs(
            hasAlternate = true, autoSwitch = true, panLine = true))
    }

    @Test
    fun rememberedLineDroppedOnlyWhenRecentlyBad() {
        val now = 100L * 24 * 3600 * 1000
        assertTrue(StartupLineRules.rememberedUsable(null, 0, now))
        assertTrue(StartupLineRules.rememberedUsable(0.9, now - 1000, now))
        assertFalse(StartupLineRules.rememberedUsable(0.1, now - 1000, now))
        // 很久以前的失败不永久拉黑。
        assertTrue(StartupLineRules.rememberedUsable(
            0.1, now - 8L * 24 * 3600 * 1000, now))
    }
}
