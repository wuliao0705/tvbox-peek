package dev.yingzhou.app

import dev.yingzhou.app.data.LocalMediaIndexReconcilePlanner
import dev.yingzhou.app.player.CastReceiverSessionArbiter
import dev.yingzhou.app.reader.AudiobookResumeResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261227Test {

    @Test fun audiobookResumeByStableIdAndGuards() {
        val tracks = listOf(
            AudiobookResumeResolver.Track("t2", "v1", 60_000L),
            AudiobookResumeResolver.Track("t1", "v1", 60_000L),
            AudiobookResumeResolver.Track("t3", "v1", 60_000L, available = false))
        // 章节重排后仍按稳定 ID 定位
        val resume = AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "t1", "v1", 5_000L), tracks, true)
        assertEquals(AudiobookResumeResolver.Kind.RESUME, resume.kind)
        assertEquals("t1", resume.trackId)
        // 版本变化不猜偏移；越界不跨章
        assertEquals("version_changed", AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "t1", "v0", 5_000L), tracks, true).reason)
        assertEquals("offset_out_of_range", AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "t1", "v1", 99_000L), tracks, true).reason)
        // 明确完成后下一章不可用 -> 待确认；目录不完整末章不判完成
        assertEquals("next_unavailable", AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "t1", "v1", 0L, true), tracks, true).reason)
        assertEquals(AudiobookResumeResolver.Kind.FINISHED, AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "t3", "v1", 0L, true), tracks, true).kind)
        assertEquals("catalog_incomplete", AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "t3", "v1", 0L, true), tracks, false).reason)
        // 重命名只认已确认映射
        assertEquals("track_missing", AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "old", "v1", 0L), tracks, true).reason)
        assertEquals(AudiobookResumeResolver.Kind.RESUME, AudiobookResumeResolver.resolve(
            AudiobookResumeResolver.Bookmark("b", "old", "v1", 0L), tracks, true,
            mapOf("old" to "t2")).kind)
    }

    @Test fun localIndexIncompleteScanNeverDeletes() {
        fun e(id: String, uri: String, size: Long = 10L, mod: Long = 1L, sid: String? = null) =
            LocalMediaIndexReconcilePlanner.Entry(id, sid, uri, size, mod)
        val old = listOf(e("a", "u/a"), e("b", "u/b", 20L, 2L), e("c", "u/c", 30L, 3L))
        val incomplete = LocalMediaIndexReconcilePlanner.plan(old, emptyList(), false, true)
        assertEquals(listOf("a", "b", "c"), incomplete.keepIds)
        assertTrue(incomplete.softDeleteCandidateIds.isEmpty())
        // 完整扫描：a 命中，b 重命名双证据唯一，c 第一次缺失只待确认，d 新增
        val plan = LocalMediaIndexReconcilePlanner.plan(old,
            listOf(e("x", "u/a"), e("y", "u/b2", 20L, 2L), e("z", "u/d", 40L, 4L)), true, true)
        assertEquals(mapOf("b" to "u/b2"), plan.renameMatches)
        assertEquals(listOf("c"), plan.pendingDeleteIds)
        assertEquals(listOf("u/d"), plan.addUris)
        // 第二次完整扫描仍缺失才成软删除候选
        val plan2 = LocalMediaIndexReconcilePlanner.plan(old,
            listOf(e("x", "u/a")), true, true, mapOf("c" to 1))
        assertEquals(listOf("c"), plan2.softDeleteCandidateIds)
    }

    @Test fun castReceiverNoPreemptAndIdempotent() {
        fun ev(t: CastReceiverSessionArbiter.EventType, s: String, g: Long, now: Long) =
            CastReceiverSessionArbiter.Event(t, s, g, now)
        var d = CastReceiverSessionArbiter.apply(CastReceiverSessionArbiter.State(),
            ev(CastReceiverSessionArbiter.EventType.START, "s1", 1L, 0L))
        assertTrue(d.accepted)
        // 新会话不抢占；重复开始幂等
        assertEquals("busy_no_preempt", CastReceiverSessionArbiter.apply(d.state,
            ev(CastReceiverSessionArbiter.EventType.START, "s2", 2L, 10L)).reason)
        assertTrue(CastReceiverSessionArbiter.apply(d.state,
            ev(CastReceiverSessionArbiter.EventType.START, "s1", 1L, 10L)).accepted)
        // 迟到代次回调拒绝；未超时不释放；超时释放
        assertEquals("stale_generation", CastReceiverSessionArbiter.apply(d.state,
            ev(CastReceiverSessionArbiter.EventType.PAUSE, "s1", 0L, 20L)).reason)
        assertFalse(CastReceiverSessionArbiter.apply(d.state,
            ev(CastReceiverSessionArbiter.EventType.TIMEOUT, "s1", 1L, 100L)).accepted)
        d = CastReceiverSessionArbiter.apply(d.state,
            ev(CastReceiverSessionArbiter.EventType.TIMEOUT, "s1", 1L, 40_000L))
        assertTrue(d.accepted)
        assertEquals(CastReceiverSessionArbiter.Phase.IDLE, d.state.phase)
    }
}
