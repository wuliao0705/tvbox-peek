package dev.yingzhou.app.ui.floating

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOrbRulesTest {

    @Test fun visibility() {
        // 退出专区且有内容、非播放页：显示。
        assertTrue(AudioOrbRules.visible(true, inOwnZone = false, onPlayerRoute = false))
        // 还在自己专区：不显示（专区内有迷你条/听书面板）。
        assertFalse(AudioOrbRules.visible(true, inOwnZone = true, onPlayerRoute = false))
        // 视频播放页：隐藏不压画面。
        assertFalse(AudioOrbRules.visible(true, inOwnZone = false, onPlayerRoute = true))
        // 无内容：不显示。
        assertFalse(AudioOrbRules.visible(false, inOwnZone = false, onPlayerRoute = false))
    }

    @Test fun progress() {
        assertEquals(0.5f, AudioOrbRules.progress(500, 1000), 0.001f)
        assertEquals(0f, AudioOrbRules.progress(500, 0), 0.001f)
        assertEquals(1f, AudioOrbRules.progress(2000, 1000), 0.001f)
        assertEquals(0.25f, AudioOrbRules.speechProgress(25, 100), 0.001f)
        assertEquals(0f, AudioOrbRules.speechProgress(25, 0), 0.001f)
    }

    @Test fun dragFractionAndSnap() {
        assertEquals(0.5f to 0.25f, AudioOrbRules.fraction(50f, 25f, 100f, 100f))
        assertEquals(1f to 0f, AudioOrbRules.fraction(999f, -5f, 100f, 100f))
        assertEquals(0f to 0.7f, AudioOrbRules.snapToEdge(0.3f, 0.7f))
        assertEquals(1f to 0.7f, AudioOrbRules.snapToEdge(0.8f, 0.7f))
        assertTrue(AudioOrbRules.panelOpensLeft(0.9f))
        assertFalse(AudioOrbRules.panelOpensLeft(0.1f))
        assertTrue(AudioOrbRules.panelOpensUp(0.9f))
        assertFalse(AudioOrbRules.panelOpensUp(0.1f))
    }

    @Test fun stackAndLabels() {
        assertEquals(0, AudioOrbRules.stackOffsetDp(0, 0.7f))
        assertEquals(-60, AudioOrbRules.stackOffsetDp(1, 0.7f))
        assertEquals(60, AudioOrbRules.stackOffsetDp(1, 0.1f))
        assertEquals("暂停", AudioOrbRules.toggleLabel(true))
        assertEquals("继续播放", AudioOrbRules.toggleLabel(false))
        assertEquals("随机播放已开", AudioOrbRules.shuffleLabel(true))
        assertEquals("随机播放已关", AudioOrbRules.shuffleLabel(false))
        assertEquals("3:05", AudioOrbRules.timeLabel(185_000))
        assertEquals("1:02:03", AudioOrbRules.timeLabel(3_723_000))
        assertEquals("0:00", AudioOrbRules.timeLabel(-1))
    }

    @Test fun effectivePlayingFollowsIntentWhileLoading() {
        // 取链/缓冲期实际没出声，但用户没按暂停：仍显示播放中，
        // 面板主按钮给「暂停」而不是「继续播放」。
        assertTrue(AudioOrbRules.effectivePlaying(isPlaying = false, wantPlay = true))
        assertEquals("暂停", AudioOrbRules.toggleLabel(
            AudioOrbRules.effectivePlaying(isPlaying = false, wantPlay = true)))
        // 用户按了暂停：意图落下，显示已暂停。
        assertFalse(AudioOrbRules.effectivePlaying(isPlaying = false, wantPlay = false))
        assertTrue(AudioOrbRules.effectivePlaying(isPlaying = true, wantPlay = false))
    }

    @Test fun compactOrbSpec() {
        // 圆框 52 仍大于 48 触控下限，面板收窄，堆叠步距=圆框+8。
        assertEquals(52, AudioOrbRules.ORB_DP)
        assertTrue(AudioOrbRules.ORB_DP >= 48)
        assertEquals(248, AudioOrbRules.PANEL_WIDTH_DP)
        assertEquals(216, AudioOrbRules.PANEL_EST_HEIGHT_DP)
        assertEquals(AudioOrbRules.ORB_DP + AudioOrbRules.STACK_GAP_DP,
            -AudioOrbRules.stackOffsetDp(1, 0.7f))
    }
}
