package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-18 稳定性审计：恢复有界、弹幕静默、脏数据校验、记忆有界。 */
class StabilityRulesTest {

    private fun decide(
        attempt: Int,
        resolving: Boolean = false,
        hasProblem: Boolean = true,
        autoSwitch: Boolean = true,
        hasAlternative: Boolean = true,
    ) = PlaybackRecoveryRules.decide(attempt, resolving, hasProblem, autoSwitch, hasAlternative)

    @Test fun recoverySequenceIsBoundedAndTerminates() {
        // 同线重试 1 次 → 自动换线最多 3 条 → 必 GIVE_UP，不存在无限重试。
        assertEquals(PlaybackRecoveryRules.Action.RETRY_SAME_LINE, decide(0))
        assertEquals(PlaybackRecoveryRules.Action.SWITCH_LINE, decide(1))
        assertEquals(PlaybackRecoveryRules.Action.SWITCH_LINE, decide(2))
        assertEquals(PlaybackRecoveryRules.Action.SWITCH_LINE, decide(3))
        assertEquals(PlaybackRecoveryRules.Action.GIVE_UP, decide(4))
        assertEquals(PlaybackRecoveryRules.Action.GIVE_UP, decide(100))
    }

    @Test fun recoveryWaitsWhileResolvingThenDecides() {
        // 取址中不叠加恢复动作；resolving 翻转后（effect 重跑）继续决策，
        // 这是修「错误文本不变 effect 不重跑、提示永久卡住」的关键一环。
        assertEquals(PlaybackRecoveryRules.Action.WAIT, decide(0, resolving = true))
        assertEquals(PlaybackRecoveryRules.Action.WAIT, decide(1, resolving = true))
        assertEquals(PlaybackRecoveryRules.Action.SWITCH_LINE, decide(1, resolving = false))
    }

    @Test fun recoveryGivesUpWhenNoAlternativeOrAutoSwitchOff() {
        assertEquals(PlaybackRecoveryRules.Action.GIVE_UP, decide(1, hasAlternative = false))
        assertEquals(PlaybackRecoveryRules.Action.GIVE_UP, decide(1, autoSwitch = false))
        // 关自动换源时同线重试仍保留一次。
        assertEquals(PlaybackRecoveryRules.Action.RETRY_SAME_LINE, decide(0, autoSwitch = false))
    }

    @Test fun noProblemClearsNoticeAndGiveUpSurfacesDiagnosis() {
        assertEquals(PlaybackRecoveryRules.Action.NO_ACTION, decide(1, hasProblem = false))
        assertTrue(PlaybackRecoveryRules.shouldClearNotice(PlaybackRecoveryRules.Action.NO_ACTION))
        assertTrue(PlaybackRecoveryRules.shouldClearNotice(PlaybackRecoveryRules.Action.GIVE_UP))
        assertFalse(PlaybackRecoveryRules.shouldClearNotice(PlaybackRecoveryRules.Action.WAIT))
        assertFalse(PlaybackRecoveryRules.shouldClearNotice(PlaybackRecoveryRules.Action.RETRY_SAME_LINE))
    }

    @Test fun recoveryDelaysAreBounded() {
        assertEquals(1_200L, PlaybackRecoveryRules.delayMs(PlaybackRecoveryRules.Action.RETRY_SAME_LINE))
        assertEquals(800L, PlaybackRecoveryRules.delayMs(PlaybackRecoveryRules.Action.SWITCH_LINE))
        assertEquals(0L, PlaybackRecoveryRules.delayMs(PlaybackRecoveryRules.Action.GIVE_UP))
    }

    @Test fun trimEldestBoundsRecoveryMemory() {
        val map = linkedMapOf<String, Int>()
        repeat(50) { map["ep$it"] = it }
        PlaybackRecoveryRules.trimEldest(map, limit = 32)
        assertEquals(32, map.size)
        assertFalse(map.containsKey("ep0"))
        assertTrue(map.containsKey("ep49"))
        PlaybackRecoveryRules.trimEldest(map, limit = 0)
        assertTrue(map.isEmpty())
    }

    @Test fun danmakuStatusNeverSurfacesAsPopup() {
        // 未匹配/未配置/失败一律静默：只进功能面板，不弹窗挡播放。
        listOf(
            "弹幕服务未匹配到本集弹幕",
            "暂无弹幕 · 可在「工具与插件」配置弹幕 API 自动匹配",
            "暂无弹幕 · 弹幕聚合已关闭，可在「设置-弹幕设置」开启",
            "弹幕加载中…",
            "",
        ).forEach { assertFalse(DanmakuStabilityRules.surfaceAsPopup(it)) }
    }

    @Test fun danmakuBudgetsAreBounded() {
        assertTrue(DanmakuStabilityRules.SOURCE_BUDGET_MS in 1..30_000L)
        assertTrue(DanmakuStabilityRules.SERVICE_BUDGET_MS in 1..60_000L)
        assertEquals(18_000L, DanmakuStabilityRules.AUTO_BUDGET_MS)
    }

    @Test fun danmakuAutoRetryScheduleAndEligibility() {
        assertEquals(listOf(3_000L, 8_000L, 20_000L), DanmakuStabilityRules.AUTO_RETRY_DELAYS_MS)
        assertEquals(3_000L, DanmakuStabilityRules.autoRetryDelayMs(0))
        assertEquals(20_000L, DanmakuStabilityRules.autoRetryDelayMs(2))
        assertEquals(null, DanmakuStabilityRules.autoRetryDelayMs(3))
        // 有服务可重试；已加载到不重试；无来源且未配置不重试；三轮后停。
        assertTrue(DanmakuStabilityRules.shouldAutoRetry(0, true, false, true, true))
        assertTrue(DanmakuStabilityRules.shouldAutoRetry(0, true, true, false, false))
        assertTrue(!DanmakuStabilityRules.shouldAutoRetry(0, false, false, true, true))
        assertTrue(!DanmakuStabilityRules.shouldAutoRetry(0, true, false, true, false))
        assertTrue(!DanmakuStabilityRules.shouldAutoRetry(0, true, false, false, true))
        assertTrue(!DanmakuStabilityRules.shouldAutoRetry(3, true, false, true, true))
    }

    @Test fun dirtyDanmakuTimesAreRejected() {
        assertEquals(1_500L, DanmakuStabilityRules.validTimeMs(1.5))
        assertEquals(0L, DanmakuStabilityRules.validTimeMs(0.0))
        assertNull(DanmakuStabilityRules.validTimeMs(Double.NaN))
        assertNull(DanmakuStabilityRules.validTimeMs(Double.POSITIVE_INFINITY))
        // 起点 2 秒宽容：[-2s,0) 钳到 0，更早仍拒绝。
        assertEquals(0L, DanmakuStabilityRules.validTimeMs(-1.0))
        assertEquals(0L, DanmakuStabilityRules.validTimeMs(-2.0))
        assertNull(DanmakuStabilityRules.validTimeMs(-2.1))
        assertNull(DanmakuStabilityRules.validTimeMs(1e18))
        assertEquals(0L, DanmakuStabilityRules.validTimeMsValue(-1L))
        assertEquals(0L, DanmakuStabilityRules.validTimeMsValue(-2_000L))
        assertNull(DanmakuStabilityRules.validTimeMsValue(-2_001L))
        assertNull(DanmakuStabilityRules.validTimeMsValue(Long.MAX_VALUE))
        assertEquals(60_000L, DanmakuStabilityRules.validTimeMsValue(60_000L))
    }

    @Test fun dirtyHeadersAreDroppedNotFatal() {
        assertTrue(DanmakuStabilityRules.headerAllowed("Referer", "https://example.com/"))
        assertTrue(DanmakuStabilityRules.headerAllowed("User-Agent", "Mozilla/5.0"))
        assertFalse(DanmakuStabilityRules.headerAllowed("", "x"))
        assertFalse(DanmakuStabilityRules.headerAllowed("Bad Name", "x"))
        assertFalse(DanmakuStabilityRules.headerAllowed("Bad:Name", "x"))
        assertFalse(DanmakuStabilityRules.headerAllowed("X-Test", "a\r\nInjected: 1"))
        assertFalse(DanmakuStabilityRules.headerAllowed("X-Test\r\nInjected", "1"))
    }
}
