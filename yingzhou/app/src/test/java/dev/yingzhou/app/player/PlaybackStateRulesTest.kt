package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化23：播放状态 UI 订阅口径——只差进度即等价，真变化不等价。 */
class PlaybackStateRulesTest {

    private fun state(positionMs: Long, durationMs: Long = 3_600_000L, playing: Boolean = true) =
        PlaybackService.PlaybackState(
            item = null, playing = playing,
            positionMs = positionMs, durationMs = durationMs,
        )

    @Test
    fun progressOnlyDifferenceIsSameUiState() {
        assertTrue(PlaybackStateRules.sameUiState(state(1_000), state(1_500)))
        assertTrue(PlaybackStateRules.sameUiState(state(1_500), state(59_000)))
    }

    @Test
    fun realChangeIsNotSameUiState() {
        assertFalse(PlaybackStateRules.sameUiState(state(1_000), state(1_000, playing = false)))
        val withError = state(1_000).copy(error = "线路失败")
        assertFalse(PlaybackStateRules.sameUiState(state(1_000), withError))
        val withTimer = state(1_000).copy(sleepDeadline = 123_456L)
        assertFalse(PlaybackStateRules.sameUiState(state(1_000), withTimer))
    }

    @Test
    fun withoutProgressZeroesOnlyProgress() {
        val stripped = PlaybackStateRules.withoutProgress(state(42_000))
        assertEquals(0L, stripped.positionMs)
        assertEquals(0L, stripped.durationMs)
        assertTrue(stripped.playing)
        // 已无进度时原样返回，不造新对象。
        val idle = PlaybackService.PlaybackState()
        assertSame(idle, PlaybackStateRules.withoutProgress(idle))
    }
}
