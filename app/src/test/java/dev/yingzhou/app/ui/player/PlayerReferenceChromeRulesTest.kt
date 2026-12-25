package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 参考录屏播放器重构：编码徽章只认真实 Format、±10 秒钳位、网速标签。 */
class PlayerReferenceChromeRulesTest {

    @Test fun codecBadgesFromRealFormat() {
        assertEquals(
            listOf("720P", "SDR", "AVC", "AAC", "立体声"),
            PlayerReferenceChromeRules.codecBadges(
                1280, 720, "video/avc", "avc1.640028", 3,
                "audio/mp4a-latm", "mp4a.40.2", 2))
        assertEquals(
            listOf("4K", "HDR", "HEVC", "E-AC3", "5.1", "10BIT"),
            PlayerReferenceChromeRules.codecBadges(
                3840, 2160, "video/hevc", "hev1.2.4.L153", 6,
                "audio/eac3", "ec-3", 6))
    }

    @Test fun unknownFormatNoFakeBadges() {
        assertEquals(emptyList<String>(), PlayerReferenceChromeRules.codecBadges(
            0, 0, null, null, -1, null, null, 0))
        assertNull(PlayerReferenceChromeRules.bitDepthLabel("avc1.640028"))
        assertNull(PlayerReferenceChromeRules.dynamicRangeLabel(-1))
    }

    @Test fun seekStepClamps() {
        assertEquals(0L, PlayerReferenceChromeRules.seekStepTargetMs(5_000, 60_000, false))
        assertEquals(60_000L, PlayerReferenceChromeRules.seekStepTargetMs(55_000, 60_000, true))
        assertEquals(20_000L, PlayerReferenceChromeRules.seekStepTargetMs(10_000, 60_000, true))
        assertEquals(0L, PlayerReferenceChromeRules.seekStepTargetMs(10_000, 0, false))
    }

    @Test fun networkSpeedLabels() {
        assertNull(PlayerReferenceChromeRules.networkSpeedLabel(0))
        assertEquals("512 B/s", PlayerReferenceChromeRules.networkSpeedLabel(512))
        assertEquals("100 KB/s", PlayerReferenceChromeRules.networkSpeedLabel(102_400))
        assertEquals("2.5 MB/s", PlayerReferenceChromeRules.networkSpeedLabel(2_621_440))
    }

    @Test fun sideKeysFullscreenOnly() {
        assertTrue(PlayerReferenceChromeRules.showSideKeys(true))
        assertFalse(PlayerReferenceChromeRules.showSideKeys(false))
        assertTrue(PlayerReferenceChromeRules.showTimerKey(false, true))
        assertFalse(PlayerReferenceChromeRules.showTimerKey(false, false))
    }
}
