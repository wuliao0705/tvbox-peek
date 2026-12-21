package dev.yingzhou.app

import dev.yingzhou.app.music.LyricTimelineResolver
import dev.yingzhou.app.reader.BookContextChunker
import dev.yingzhou.app.ui.TvFocusRestorePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261221Test {
    @Test fun lyricTimelineMergesAndClamps() {
        val r = LyricTimelineResolver.resolve(listOf(
            LyricTimelineResolver.Seed("第二句", 5_000, LyricTimelineResolver.Source.LRC, 1),
            LyricTimelineResolver.Seed("第一句", 1_000, LyricTimelineResolver.Source.LRC, 0),
            LyricTimelineResolver.Seed("第一句", 1_000, LyricTimelineResolver.Source.TTML, 2),
            LyricTimelineResolver.Seed("合唱", 1_000, LyricTimelineResolver.Source.LRC, 3),
            LyricTimelineResolver.Seed("无时间行", null, LyricTimelineResolver.Source.LRC, 4),
            LyricTimelineResolver.Seed("  ", 2_000, LyricTimelineResolver.Source.LRC, 5),
        ), trackDurationMs = 9_000)
        val timed = r as LyricTimelineResolver.Resolution.Timed
        assertEquals(2, timed.cues.size)
        assertEquals("第一句\n合唱", timed.cues[0].text) // 同刻去重+合并
        assertEquals(5_000L, timed.cues[0].endMs)
        assertEquals(9_000L, timed.cues[1].endMs) // 末行取曲长
        assertEquals("无时间行", timed.fallbackText)
        assertEquals(0, LyricTimelineResolver.activeIndex(timed.cues, 1_000)) // start 含
        assertEquals(1, LyricTimelineResolver.activeIndex(timed.cues, 5_000)) // end 不含
        assertEquals(-1, LyricTimelineResolver.activeIndex(timed.cues, 500))
        // 负偏移钳制、无时间轴返回静态
        val shifted = LyricTimelineResolver.resolve(
            listOf(LyricTimelineResolver.Seed("x", 100)), offsetMs = -500)
            as LyricTimelineResolver.Resolution.Timed
        assertEquals(0L, shifted.cues[0].startMs)
        assertTrue(LyricTimelineResolver.resolve(
            listOf(LyricTimelineResolver.Seed("静态歌词", null)))
            is LyricTimelineResolver.Resolution.Static)
    }

    @Test fun bookChunkerKeepsCitationAndOverlap() {
        val long = "第一句内容。" .repeat(60) // 360 字
        val chunks = BookContextChunker.chunk(listOf(
            BookContextChunker.Block("b1", "c1", "p1", 0, long),
            BookContextChunker.Block("b1", "c1", "p2", 1, "   "),
            BookContextChunker.Block("b1", "c2", "p3", 2, "短章。"),
        ), BookContextChunker.Config(maxChars = 200, overlapChars = 50))
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.text.length <= 200 })
        assertTrue(chunks.none { it.blockId == "p2" }) // 空块跳过
        assertEquals("c2", chunks.last().chapterId) // 不跨章
        // id 稳定：重跑一致（幂等）
        val again = BookContextChunker.chunk(listOf(
            BookContextChunker.Block("b1", "c1", "p1", 0, long)),
            BookContextChunker.Config(maxChars = 200, overlapChars = 50))
        assertEquals(chunks.first().id, again.first().id)
        // 非法配置被钳制不崩
        assertTrue(BookContextChunker.chunk(listOf(
            BookContextChunker.Block("b", "c", "p", 0, "你好世界。")),
            BookContextChunker.Config(maxChars = 1, overlapChars = 9999)).isNotEmpty())
    }

    @Test fun tvFocusRestoreFallbacks() {
        val items = listOf(
            TvFocusRestorePolicy.Item("a", "row1"),
            TvFocusRestorePolicy.Item("b", "row1"),
            TvFocusRestorePolicy.Item("c", "row2"),
            TvFocusRestorePolicy.Item("d", "row1", visible = false),
        )
        fun req(target: String, group: String = "row1") =
            TvFocusRestorePolicy.Request(target, group, generation = 1, currentGeneration = 1, defaultId = "c")
        assertEquals("b", TvFocusRestorePolicy.restore(items, req("b")).focusId)
        // 原项被删 -> 同组邻近（不可见的 d 不选）
        val neighbor = TvFocusRestorePolicy.restore(items, req("gone"), previousIndex = 1)
        assertEquals(TvFocusRestorePolicy.Reason.NEIGHBOR_SAME_GROUP, neighbor.reason)
        assertTrue(neighbor.focusId in listOf("a", "b"))
        // 组也没了 -> 页面默认
        assertEquals("c", TvFocusRestorePolicy.restore(items, req("gone", "rowX")).focusId)
        // 代次过期/用户已动/锁定 -> 不抢焦点
        assertEquals(TvFocusRestorePolicy.Reason.STALE_GENERATION,
            TvFocusRestorePolicy.restore(items, req("b").copy(currentGeneration = 2)).reason)
        assertEquals(TvFocusRestorePolicy.Reason.USER_MOVED,
            TvFocusRestorePolicy.restore(items, req("b").copy(userMovedFocus = true)).reason)
        assertEquals(TvFocusRestorePolicy.Reason.LOCKED,
            TvFocusRestorePolicy.restore(items, req("b").copy(focusLocked = true)).reason)
    }
}
