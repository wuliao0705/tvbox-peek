package dev.yingzhou.app.data.identity

import org.junit.Assert.*
import org.junit.Test

/** 路E：起播自愈/自动换线路 + 候选源择优不阻塞起播。 */
class PlaybackRecoveryTest {

    private fun line(id: String, probe: Long? = null, h: Int = 1080, rate: Double? = 0.9, failedAt: Long = 0L) =
        LineCandidate(id, "src-$id", probe, h, rate, failedAt)

    @Test fun resolveFailedSwitchesImmediately() {
        val d = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.RESOLVE_FAILED, 0, "a", setOf("a"),
            listOf(line("a"), line("b", probe = 200)),
        )
        assertEquals(RecoveryAction.SWITCH_LINE, d.action)
        assertEquals("b", d.targetLineId)
    }

    @Test fun networkTimeoutRetriesSameOnceThenSwitches() {
        val first = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.NETWORK_TIMEOUT, 0, "a", emptySet(),
            listOf(line("a"), line("b")),
        )
        assertEquals(RecoveryAction.RETRY_SAME, first.action)
        val second = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.NETWORK_TIMEOUT, 1, "a", setOf("a"),
            listOf(line("a"), line("b")),
        )
        assertEquals(RecoveryAction.SWITCH_LINE, second.action)
        assertEquals("b", second.targetLineId)
    }

    @Test fun stallDowngradesBeforeSwitching() {
        val d = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.STALL, 0, "a", emptySet(),
            listOf(line("a"), line("b")), canDowngrade = true,
        )
        assertEquals(RecoveryAction.DOWNGRADE_QUALITY, d.action)
        val noDown = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.STALL, 0, "a", emptySet(),
            listOf(line("a"), line("b")), canDowngrade = false,
        )
        assertEquals(RecoveryAction.SWITCH_LINE, noDown.action)
    }

    @Test fun attemptsCappedAndNoLoop() {
        val capped = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.RESOLVE_FAILED,
            PlaybackSelfHealRules.MAX_RECOVERY_ATTEMPTS, "a", emptySet(),
            listOf(line("a"), line("b")),
        )
        assertEquals(RecoveryAction.GIVE_UP, capped.action)
        // 全部线路都试过：放弃，不死循环。
        val allTried = PlaybackSelfHealRules.decide(
            PlaybackFailureKind.RESOLVE_FAILED, 1, "b", setOf("a", "b"),
            listOf(line("a"), line("b")),
        )
        assertEquals(RecoveryAction.GIVE_UP, allTried.action)
    }

    @Test fun stallThresholdAndBackoff() {
        assertFalse(PlaybackSelfHealRules.isStall(3_000L))
        assertTrue(PlaybackSelfHealRules.isStall(8_000L))
        assertEquals(500L, PlaybackSelfHealRules.backoffMs(0))
        assertEquals(1_000L, PlaybackSelfHealRules.backoffMs(1))
        assertEquals(4_000L, PlaybackSelfHealRules.backoffMs(9))
    }

    @Test fun rankPrefersFastAndClear() {
        val ranked = SourceCandidateRanker.rank(
            listOf(
                line("slow-clear", probe = 4_000, h = 2160),
                line("fast-clear", probe = 200, h = 1080),
                line("fast-blur", probe = 200, h = 480),
            ),
        )
        assertEquals("fast-clear", ranked.first().lineId)
    }

    @Test fun unprobedNotPunishedStartupNotBlocked() {
        // 未探线路给中性分：探针没回来也立刻选得出，不等。
        val pick = SourceCandidateRanker.pickForStartup(
            listOf(line("unprobed"), line("known-bad", probe = 9_000, h = 480, rate = 0.1)),
        )
        assertEquals("unprobed", pick?.lineId)
        assertNull(SourceCandidateRanker.pickForStartup(emptyList()))
    }

    @Test fun recentFailureCooldownDemotes() {
        val now = 1_000_000L
        val ranked = SourceCandidateRanker.rank(
            listOf(
                line("just-failed", probe = 100, failedAt = now - 5_000),
                line("steady", probe = 600),
            ),
            nowMs = now,
        )
        assertEquals("steady", ranked.first().lineId)
    }

    @Test fun betterLineOnlyOnMeaningfulGain() {
        val cands = listOf(
            line("cur", probe = 2_500, h = 720, rate = 0.5),
            line("much-better", probe = 150, h = 2160, rate = 0.99),
        )
        assertEquals(
            "much-better",
            SourceCandidateRanker.betterLineAfterStartup(cands, "cur")?.lineId,
        )
        val close = listOf(line("cur", probe = 300), line("peer", probe = 280))
        assertNull(SourceCandidateRanker.betterLineAfterStartup(close, "cur"))
        assertNull(SourceCandidateRanker.betterLineAfterStartup(close, "missing"))
    }
}
