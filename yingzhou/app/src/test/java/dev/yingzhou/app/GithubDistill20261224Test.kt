package dev.yingzhou.app

import dev.yingzhou.app.player.WatchPartySyncPolicy
import dev.yingzhou.app.plugin.SourceAccessPolicyEvaluator
import dev.yingzhou.app.reader.SeriesVolumeGapAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261224Test {

    @Test fun watchPartyIgnoresStaleAndGaps() {
        var s = WatchPartySyncPolicy.reduce(
            WatchPartySyncPolicy.SessionState(),
            WatchPartySyncPolicy.Event(1L, 1L, "host", true, 1_000L))
        assertEquals(1_000L, s.positionMs)
        // 重复序号忽略
        s = WatchPartySyncPolicy.reduce(s,
            WatchPartySyncPolicy.Event(1L, 1L, "host", false, 9_999L))
        assertTrue(s.playing)
        // 序号缺口只标记要快照，不推进
        s = WatchPartySyncPolicy.reduce(s,
            WatchPartySyncPolicy.Event(1L, 5L, "host", false, 9_999L))
        assertTrue(s.needsSnapshot)
        assertEquals(1L, s.lastSeq)
        // 非主持者同代际事件忽略；新代际换主持者
        s = WatchPartySyncPolicy.reduce(s,
            WatchPartySyncPolicy.Event(1L, 2L, "guest", false, 0L))
        assertEquals(1L, s.lastSeq)
        s = WatchPartySyncPolicy.reduce(s,
            WatchPartySyncPolicy.Event(2L, 1L, "guest", false, 2_000L))
        assertEquals("guest", s.hostId)
        assertFalse(s.needsSnapshot)
        // 冻结后控制事件不生效
        val frozen = WatchPartySyncPolicy.freeze(s)
        assertEquals(frozen, WatchPartySyncPolicy.reduce(frozen,
            WatchPartySyncPolicy.Event(2L, 2L, "guest", true, 3_000L)))
        // 漂移分级
        assertEquals(WatchPartySyncPolicy.DriftAction.NONE,
            WatchPartySyncPolicy.drift(1_000L, 1_100L, 50L, true))
        assertEquals(WatchPartySyncPolicy.DriftAction.RATE_NUDGE,
            WatchPartySyncPolicy.drift(1_000L, 2_000L, 50L, true))
        assertEquals(WatchPartySyncPolicy.DriftAction.NONE,
            WatchPartySyncPolicy.drift(1_000L, 2_000L, 50L, false))
        assertEquals(WatchPartySyncPolicy.DriftAction.SEEK,
            WatchPartySyncPolicy.drift(1_000L, 9_000L, 50L, false))
        assertEquals(WatchPartySyncPolicy.DriftAction.HOLD,
            WatchPartySyncPolicy.drift(1_000L, 9_000L, 5_000L, true))
    }

    @Test fun seriesGapNeedsExpectedSetForConfirmed() {
        val volumes = listOf(
            SeriesVolumeGapAnalyzer.Volume(1),
            SeriesVolumeGapAnalyzer.Volume(2),
            SeriesVolumeGapAnalyzer.Volume(2, editionKey = "reprint"),
            SeriesVolumeGapAnalyzer.Volume(4),
            SeriesVolumeGapAnalyzer.Volume(null,
                SeriesVolumeGapAnalyzer.Kind.SPECIAL),
            SeriesVolumeGapAnalyzer.Volume(null),
        )
        val noExpected = SeriesVolumeGapAnalyzer.analyze(volumes)
        assertEquals(emptyList<Int>(), noExpected.confirmedMissing)
        assertEquals(listOf(3), noExpected.possibleMissing)
        assertEquals(listOf(1, 2, 4), noExpected.presentMain)
        assertEquals(1, noExpected.unknownCount)
        val withExpected = SeriesVolumeGapAnalyzer.analyze(
            volumes, setOf(1, 2, 3, 4, 5))
        assertEquals(listOf(3, 5), withExpected.confirmedMissing)
        assertEquals(emptyList<Int>(), withExpected.possibleMissing)
    }

    @Test fun sourceAccessBlocksPaywallDrmAndUnknown() {
        fun eval(op: SourceAccessPolicyEvaluator.Operation,
                 kind: SourceAccessPolicyEvaluator.AccessKind) =
            SourceAccessPolicyEvaluator.evaluate(op, kind)
        assertTrue(eval(SourceAccessPolicyEvaluator.Operation.REMOTE_FETCH,
            SourceAccessPolicyEvaluator.AccessKind.PUBLIC_FREE).allowed)
        assertTrue(eval(SourceAccessPolicyEvaluator.Operation.LOCAL_READ,
            SourceAccessPolicyEvaluator.AccessKind.LOCAL_USER_FILE).allowed)
        assertFalse(eval(SourceAccessPolicyEvaluator.Operation.REMOTE_FETCH,
            SourceAccessPolicyEvaluator.AccessKind.LOCAL_USER_FILE).allowed)
        assertEquals(SourceAccessPolicyEvaluator.Reason.PAYWALL_BLOCKED,
            eval(SourceAccessPolicyEvaluator.Operation.REMOTE_PLAY,
                SourceAccessPolicyEvaluator.AccessKind.PAYWALL).reason)
        assertEquals(SourceAccessPolicyEvaluator.Reason.DRM_BLOCKED,
            eval(SourceAccessPolicyEvaluator.Operation.REMOTE_PLAY,
                SourceAccessPolicyEvaluator.AccessKind.DRM_OR_ENCRYPTED).reason)
        assertEquals(SourceAccessPolicyEvaluator.Reason.AUTH_BYPASS_BLOCKED,
            eval(SourceAccessPolicyEvaluator.Operation.REMOTE_FETCH,
                SourceAccessPolicyEvaluator.AccessKind.AUTH_BYPASS).reason)
        assertFalse(eval(SourceAccessPolicyEvaluator.Operation.REMOTE_FETCH,
            SourceAccessPolicyEvaluator.AccessKind.UNKNOWN).allowed)
    }
}
