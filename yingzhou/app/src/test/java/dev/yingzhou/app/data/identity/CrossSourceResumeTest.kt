package dev.yingzhou.app.data.identity

import org.junit.Assert.*
import org.junit.Test

/** 路E：跨源续播换源同集接续。 */
class CrossSourceResumeTest {

    private fun eps(range: IntRange, src: String = "s2") =
        range.map { EpisodeMapping.refOf(src, "e$it", "第${it}集") }

    @Test fun sameEpisodeCarriesPosition() {
        val d = CrossSourceResumeRules.decide(
            ResumePoint(EpisodeKey(1, 3), 600_000L, 2_700_000L), eps(1..10),
        )
        assertEquals(ResumeAction.SAME_EPISODE, d.action)
        assertEquals("e3", d.target?.episodeId)
        assertEquals(600_000L, d.startPositionMs)
    }

    @Test fun finishedGoesNextEpisode() {
        val d = CrossSourceResumeRules.decide(
            ResumePoint(EpisodeKey(1, 3), 2_690_000L, 2_700_000L), eps(1..10),
        )
        assertEquals(ResumeAction.NEXT_EPISODE, d.action)
        assertEquals("e4", d.target?.episodeId)
        assertEquals(0L, d.startPositionMs)
    }

    @Test fun finishedAtLastEpisodeStays() {
        val d = CrossSourceResumeRules.decide(
            ResumePoint(EpisodeKey(1, 10), 2_690_000L, 2_700_000L), eps(1..10),
        )
        assertEquals(ResumeAction.SAME_EPISODE, d.action)
        assertEquals("e10", d.target?.episodeId)
    }

    @Test fun missingEpisodeDegradesNearestForward() {
        // 目标源缺第 5 集（只有 1-4、6-8）：降级到第 6 集并明示非同集。
        val target = eps(1..4) + eps(6..8)
        val d = CrossSourceResumeRules.decide(
            ResumePoint(EpisodeKey(1, 5), 100_000L, 2_700_000L), target,
        )
        assertEquals(ResumeAction.NEAREST_AVAILABLE, d.action)
        assertEquals("e6", d.target?.episodeId)
        assertEquals(0L, d.startPositionMs)
    }

    @Test fun emptyTargetUnavailable() {
        val d = CrossSourceResumeRules.decide(
            ResumePoint(EpisodeKey(1, 1), 0L, 0L), emptyList(),
        )
        assertEquals(ResumeAction.UNAVAILABLE, d.action)
        assertNull(d.target)
    }

    @Test fun carryPositionScalesByDurationRatio() {
        // 不同剪辑版：原 45 分钟看到一半，目标 90 分钟版应落到约 45 分钟处。
        assertEquals(
            2_700_000L,
            CrossSourceResumeRules.carryPosition(1_350_000L, 2_700_000L, 5_400_000L),
        )
        // 时长接近原样带；目标未知原样带；不越过片尾留 5 秒。
        assertEquals(600_000L, CrossSourceResumeRules.carryPosition(600_000L, 2_700_000L, 2_750_000L))
        assertEquals(600_000L, CrossSourceResumeRules.carryPosition(600_000L, 2_700_000L, 0L))
        assertEquals(2_695_000L, CrossSourceResumeRules.carryPosition(2_699_000L, 2_700_000L, 2_700_000L))
    }

    @Test fun finishedRules() {
        assertTrue(CrossSourceResumeRules.isFinished(970L, 1000L))
        assertTrue(CrossSourceResumeRules.isFinished(2_640_000L, 2_700_000L)) // 97.7%
        assertFalse(CrossSourceResumeRules.isFinished(100_000L, 2_700_000L))
        assertFalse(CrossSourceResumeRules.isFinished(100_000L, 0L)) // 时长未知不判
    }
}
