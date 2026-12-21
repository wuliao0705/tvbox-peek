package dev.yingzhou.app.data

import org.junit.Assert.*
import org.junit.Test

/** 2026-12-21 续学轮 Top1/Top3 纯逻辑：配置预检与直播健康分。 */
class LearnMore20261221RulesTest {

    @Test fun preflightRejectsEmptyAndUnreachable() {
        assertTrue(
            ConfigImportPreflightRules.judge(
                ConfigImportPreflightRules.ProbeResult(0, 0, sampleReachable = false)
            ) is ConfigImportPreflightRules.Verdict.Reject
        )
        assertTrue(
            ConfigImportPreflightRules.judge(
                ConfigImportPreflightRules.ProbeResult(50, 3, sampleReachable = false)
            ) is ConfigImportPreflightRules.Verdict.Reject
        )
        assertEquals(
            ConfigImportPreflightRules.Verdict.Accept,
            ConfigImportPreflightRules.judge(
                ConfigImportPreflightRules.ProbeResult(50, 3, sampleReachable = true)
            )
        )
        // 直播-only 配置无点播站也可接受。
        assertEquals(
            ConfigImportPreflightRules.Verdict.Accept,
            ConfigImportPreflightRules.judge(
                ConfigImportPreflightRules.ProbeResult(0, 5, sampleReachable = true, liveOnly = true)
            )
        )
    }

    @Test fun snapshotRetentionKeepsFiveAndProtected() {
        val ids = (1..8).map { "s$it" }
        assertEquals(listOf("s1", "s2", "s3"), ConfigImportPreflightRules.snapshotsToPrune(ids))
        assertEquals(
            listOf("s2", "s3"),
            ConfigImportPreflightRules.snapshotsToPrune(ids, protectedId = "s1")
        )
        assertTrue(ConfigImportPreflightRules.snapshotsToPrune(ids.take(5)).isEmpty())
    }

    @Test fun liveHealthScoreAndRank() {
        val good = LiveChannelHealthRules.LineStats("a", 10, 10, 800L, 0, 60_000L)
        val bad = LiveChannelHealthRules.LineStats("b", 10, 2, 6_000L, 8, 30L * 24 * 3600 * 1000)
        val unknown = LiveChannelHealthRules.LineStats("c", 0, 0)
        assertTrue(LiveChannelHealthRules.score(good) > LiveChannelHealthRules.score(unknown))
        assertTrue(LiveChannelHealthRules.score(unknown) > LiveChannelHealthRules.score(bad))
        assertEquals(
            listOf("a", "c", "b"),
            LiveChannelHealthRules.rank(listOf(bad, unknown, good)).map { it.lineId }
        )
        // 固定线路置顶，即使健康分低。
        val pinnedBad = bad.copy(pinned = true)
        assertEquals("b", LiveChannelHealthRules.rank(listOf(good, pinnedBad)).first().lineId)
    }

    @Test fun failoverRules() {
        assertTrue(LiveChannelHealthRules.shouldFailover(true, 0L, 0))
        assertTrue(LiveChannelHealthRules.shouldFailover(false, 9_000L, 0))
        assertFalse(LiveChannelHealthRules.shouldFailover(false, 3_000L, 0))
        // 60 秒内切满 3 次停手；固定线路缓冲不切、彻底失败才切。
        assertFalse(LiveChannelHealthRules.shouldFailover(true, 0L, 3))
        assertFalse(LiveChannelHealthRules.shouldFailover(false, 9_000L, 0, currentPinned = true))
        assertTrue(LiveChannelHealthRules.shouldFailover(true, 0L, 0, currentPinned = true))
    }
}
