package dev.yingzhou.app

import dev.yingzhou.app.player.ResumeAppendGate
import dev.yingzhou.app.reader.OpdsPageReducer
import dev.yingzhou.app.subscription.CatalogSnapshotGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261223Test {

    @Test fun catalogGateProtectsTrustedSnapshot() {
        fun ids(n: Int) = (1..n).map { "item-$it" }.toSet()
        val current = CatalogSnapshotGate.Snapshot("cat:v1", 10L, true, ids(10))
        fun decide(
            candidate: CatalogSnapshotGate.Snapshot,
            baseline: CatalogSnapshotGate.Snapshot? = current,
        ) = CatalogSnapshotGate.decide("cat:v1", 11L, baseline, candidate)
        val next = current.copy(generation = 11L)
        assertEquals(CatalogSnapshotGate.Decision.PUBLISH, decide(next, null))
        assertEquals(CatalogSnapshotGate.Decision.PUBLISH,
            decide(next.copy(itemIds = ids(7)))) // 恰 70% 放行
        assertEquals(CatalogSnapshotGate.Decision.REVIEW_CONTENT_LOSS,
            decide(next.copy(itemIds = ids(6))))
        // 数量暴增但原内容消失同样拦
        assertEquals(CatalogSnapshotGate.Decision.REVIEW_CONTENT_LOSS,
            decide(next.copy(itemIds = ids(2) + (1..100).map { "other-$it" })))
        assertEquals(CatalogSnapshotGate.Decision.KEEP_EMPTY,
            decide(next.copy(itemIds = emptySet())))
        assertEquals(CatalogSnapshotGate.Decision.KEEP_INCOMPLETE,
            decide(next.copy(complete = false)))
        assertEquals(CatalogSnapshotGate.Decision.IGNORE_STALE,
            decide(next.copy(generation = 9L)))
        assertEquals(CatalogSnapshotGate.Decision.REVIEW_IDENTITY,
            decide(next.copy(scope = "other:v1")))
        assertEquals(CatalogSnapshotGate.Decision.REVIEW_IDENTITY,
            decide(next, current.copy(complete = false)))
    }

    @Test fun resumeGateOnlyAppendsVerifiedPart() {
        val entity = ResumeAppendGate.Entity("media:001", "\"v1\"", true)
        val local = ResumeAppendGate.LocalPrefix(entity, 40L, 100L)
        val valid = ResumeAppendGate.ResponsePart(
            206, entity, ResumeAppendGate.ContentRange(40L, 99L, 100L), 60L, 60L)
        assertEquals(ResumeAppendGate.Decision.APPEND,
            ResumeAppendGate.decide(local, valid))
        // 服务器忽略 Range 返回 200 全量，绝不追加
        assertEquals(ResumeAppendGate.Decision.FRESH_ONLY,
            ResumeAppendGate.decide(local, valid.copy(statusCode = 200)))
        assertEquals(ResumeAppendGate.Decision.VERIFY_LOCAL,
            ResumeAppendGate.decide(local, valid.copy(statusCode = 416)))
        assertEquals(ResumeAppendGate.Decision.HOLD,
            ResumeAppendGate.decide(local,
                valid.copy(range = ResumeAppendGate.ContentRange(41L, 99L, 100L))))
        assertEquals(ResumeAppendGate.Decision.FRESH_ONLY,
            ResumeAppendGate.decide(local,
                valid.copy(entity = entity.copy(etag = "\"v2\""))))
        val weak = entity.copy(etag = "W/\"v1\"")
        assertEquals(ResumeAppendGate.Decision.FRESH_ONLY,
            ResumeAppendGate.decide(local.copy(entity = weak),
                valid.copy(entity = weak)))
        assertEquals(ResumeAppendGate.Decision.HOLD,
            ResumeAppendGate.decide(local, valid.copy(stagedBytes = 59L)))
        assertEquals(ResumeAppendGate.Decision.HOLD,
            ResumeAppendGate.decide(local.copy(savedBytes = 100L), valid))
    }

    @Test fun opdsReducerDedupesAndStopsOnLoopOrAuth() {
        val e1 = OpdsPageReducer.Entry("a", null, "甲")
        val e2 = OpdsPageReducer.Entry(null, "https://x.test/b/", "乙")
        val noIdentity = OpdsPageReducer.Entry(null, null, "无身份")
        var state = OpdsPageReducer.reduce(
            OpdsPageReducer.State(), "https://x.test/p1",
            listOf(e1, e2, noIdentity), "https://x.test/p2")
        assertEquals(2, state.entries.size) // 无身份条目丢弃
        assertTrue(state.canLoadMore)
        // 第二页重复条目去重，下一页指回第一页视为循环终止
        state = OpdsPageReducer.reduce(
            state, "https://x.test/p2", listOf(e1), "https://x.test/p1")
        assertEquals(2, state.entries.size)
        assertTrue(state.exhausted)
        assertFalse(state.canLoadMore)
        // 鉴权失败保留已有条目且不误判读完
        val authFailed = OpdsPageReducer.reduce(
            state, "https://x.test/p3", emptyList(), null,
            OpdsPageReducer.PageError.AUTH_FAILED)
        assertEquals(2, authFailed.entries.size)
        assertEquals(OpdsPageReducer.PageError.AUTH_FAILED, authFailed.error)
        assertFalse(authFailed.canLoadMore)
    }
}
