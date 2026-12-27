package dev.yingzhou.app

import dev.yingzhou.app.player.EpisodeRetentionPlanner
import dev.yingzhou.app.reader.BookMetadataProvenanceResolver
import dev.yingzhou.app.subscription.RecordingReservationPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261225R15Test {

    @Test fun metadataUserPinnedWinsAndConflictNeedsConfirmation() {
        val r = BookMetadataProvenanceResolver.resolve("title", listOf(
            BookMetadataProvenanceResolver.Candidate("title", " 文件名标题 ",
                BookMetadataProvenanceResolver.Source.FILENAME),
            BookMetadataProvenanceResolver.Candidate("title", "嵌入标题",
                BookMetadataProvenanceResolver.Source.EMBEDDED),
            BookMetadataProvenanceResolver.Candidate("title", "我的标题",
                BookMetadataProvenanceResolver.Source.USER_PINNED),
        ))
        assertEquals("我的标题", r.value)
        assertFalse(r.needsConfirmation)
        val conflict = BookMetadataProvenanceResolver.resolve("author", listOf(
            BookMetadataProvenanceResolver.Candidate("author", "甲",
                BookMetadataProvenanceResolver.Source.EMBEDDED),
            BookMetadataProvenanceResolver.Candidate("author", "乙",
                BookMetadataProvenanceResolver.Source.EMBEDDED),
            BookMetadataProvenanceResolver.Candidate("author", "",
                BookMetadataProvenanceResolver.Source.USER_PINNED),
        ))
        assertTrue(conflict.needsConfirmation)
        assertNull(conflict.value)
        assertEquals(3, conflict.candidates.size)
    }

    @Test fun retentionProtectsPinnedAndUnfinished() {
        fun ep(id: String, at: Long, state: EpisodeRetentionPlanner.PlayState,
               pinned: Boolean = false, resume: Long = 0L) =
            EpisodeRetentionPlanner.Episode(id, at, 100L, pinned, state, resume)
        val plan = EpisodeRetentionPlanner.plan(listOf(
            ep("old", 100L, EpisodeRetentionPlanner.PlayState.FINISHED),
            ep("mid", 200L, EpisodeRetentionPlanner.PlayState.FINISHED),
            ep("new", 300L, EpisodeRetentionPlanner.PlayState.FINISHED),
            ep("pin", 50L, EpisodeRetentionPlanner.PlayState.FINISHED, pinned = true),
            ep("half", 60L, EpisodeRetentionPlanner.PlayState.IN_PROGRESS, resume = 5L),
            ep("unk", 70L, EpisodeRetentionPlanner.PlayState.UNKNOWN),
        ), EpisodeRetentionPlanner.Policy(keepNewestCount = 1), nowMs = 1_000L)
        assertEquals(listOf("old", "mid"), plan.cleanupCandidateIds)
        assertEquals("pinned", plan.protectedReasons["pin"])
        assertTrue(plan.protectedReasons.containsKey("half"))
        assertTrue(plan.protectedReasons.containsKey("unk"))
        val invalid = EpisodeRetentionPlanner.plan(emptyList(),
            EpisodeRetentionPlanner.Policy(keepNewestCount = -1), nowMs = 1_000L)
        assertTrue(invalid.cleanupCandidateIds.isEmpty())
    }

    @Test fun recordingRejectsUnknownRightsAndCapacityConflict() {
        fun res(id: String, start: Long, end: Long,
                rights: RecordingReservationPlanner.Rights =
                    RecordingReservationPlanner.Rights.ALLOWED, epg: Long = 2L) =
            RecordingReservationPlanner.Reservation(id, "ch1", start, end, rights, epg)
        val plan = RecordingReservationPlanner.plan(listOf(
            res("a", 0L, 100L),
            res("b", 100L, 200L), // 边界相接不冲突
            res("c", 50L, 150L),  // 与 a/b 重叠，容量 1 拒绝
            res("d", 300L, 400L, RecordingReservationPlanner.Rights.UNKNOWN),
            res("e", 300L, 400L, epg = 1L), // EPG 过期待重校验
        ), maxConcurrent = 1, currentEpgVersion = 2L)
        assertEquals(listOf("a", "b"), plan.acceptedIds)
        assertEquals("capacity_conflict", plan.rejected["c"])
        assertTrue(plan.rejected["d"]!!.startsWith("rights_not_allowed"))
        assertEquals(listOf("e"), plan.needsConfirmationIds)
        val unknownCapacity = RecordingReservationPlanner.plan(
            listOf(res("a", 0L, 100L)), maxConcurrent = null)
        assertTrue(unknownCapacity.acceptedIds.isEmpty())
        assertEquals(listOf("a"), unknownCapacity.needsConfirmationIds)
    }
}
