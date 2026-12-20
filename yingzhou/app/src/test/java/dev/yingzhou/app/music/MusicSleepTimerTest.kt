package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 睡眠定时（Spotify 式预设/播完本曲）纯规则。 */
class MusicSleepTimerTest {

    @Test fun presetsAreSpotifySteps() {
        assertEquals(listOf(5, 10, 15, 30, 45, 60), MusicSleepTimerRules.PRESET_MINUTES)
        assertTrue(MusicSleepTimerRules.isPreset(15))
        assertFalse(MusicSleepTimerRules.isPreset(7))
        assertFalse(MusicSleepTimerRules.isPreset(0))
    }

    @Test fun deadlineOnlyForPresets() {
        assertEquals(1_000L + 5 * 60_000L, MusicSleepTimerRules.deadlineMs(1_000L, 5))
        assertEquals(60 * 60_000L, MusicSleepTimerRules.deadlineMs(0L, 60))
        assertNull(MusicSleepTimerRules.deadlineMs(0L, 7))
        assertNull(MusicSleepTimerRules.deadlineMs(0L, -5))
    }

    @Test fun remainAndExpiry() {
        assertEquals(90_000L, MusicSleepTimerRules.remainMs(100_000L, 10_000L))
        assertEquals(0L, MusicSleepTimerRules.remainMs(100_000L, 200_000L))
        assertFalse(MusicSleepTimerRules.expired(100_000L, 99_999L))
        assertTrue(MusicSleepTimerRules.expired(100_000L, 100_000L))
        // 未设定时（0）永不算到期，避免误暂停。
        assertFalse(MusicSleepTimerRules.expired(0L, Long.MAX_VALUE))
    }

    @Test fun endOfTrackRemainNeedsKnownDuration() {
        assertEquals(30_000L, MusicSleepTimerRules.endOfTrackRemainMs(150_000L, 180_000L))
        assertEquals(0L, MusicSleepTimerRules.endOfTrackRemainMs(200_000L, 180_000L))
        assertNull(MusicSleepTimerRules.endOfTrackRemainMs(10_000L, 0L))
        assertNull(MusicSleepTimerRules.endOfTrackRemainMs(10_000L, -1L))
    }

    @Test fun fadeCurveSharedWithDetailRules() {
        // 最后 30 秒渐弱、之前满音量、到期为 0（MusicPlayer 执行口径）。
        assertEquals(1f, MusicDetailRules.sleepVolumeFactor(45_000L), 0.001f)
        assertEquals(0.5f, MusicDetailRules.sleepVolumeFactor(15_000L), 0.001f)
        assertEquals(0f, MusicDetailRules.sleepVolumeFactor(0L), 0.001f)
    }

    @Test fun formatRemainRoundsUp() {
        assertEquals("0:00", MusicSleepTimerRules.formatRemain(0L))
        assertEquals("0:01", MusicSleepTimerRules.formatRemain(1L))
        assertEquals("5:00", MusicSleepTimerRules.formatRemain(5 * 60_000L))
        assertEquals("12:34", MusicSleepTimerRules.formatRemain(12 * 60_000L + 33_500L))
        assertEquals("1:00:00", MusicSleepTimerRules.formatRemain(60 * 60_000L))
        assertEquals("0:00", MusicSleepTimerRules.formatRemain(-5_000L))
    }

    @Test fun labels() {
        assertEquals("", MusicSleepTimerRules.label(MusicSleepMode.OFF, 60_000L))
        assertEquals("播完本曲后暂停",
            MusicSleepTimerRules.label(MusicSleepMode.END_OF_TRACK, 0L))
        assertEquals("睡眠定时剩 4:59",
            MusicSleepTimerRules.label(MusicSleepMode.MINUTES, 299_000L))
    }
}
