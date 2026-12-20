package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveDolbyRulesTest {

    @Test fun liveBufferAlignsGoodBoy() {
        val live = LiveDolbyRules.LIVE_BUFFER
        assertEquals(500, live.startMs)
        assertEquals(1_000, live.rebufferMs)
        assertEquals(15_000, live.maxMs)
        // DefaultLoadControl 断言：min 不得小于起播/重缓冲门槛，max 不得小于 min。
        assertTrue(live.minMs >= live.rebufferMs && live.maxMs >= live.minMs)
        assertTrue(live.minOffsetMs <= live.targetOffsetMs &&
            live.targetOffsetMs <= live.maxOffsetMs)
    }

    @Test fun liveSourceKinds() {
        assertTrue(LiveDolbyRules.isLiveSourceKind("LIVE"))
        assertTrue(LiveDolbyRules.isLiveSourceKind("live_m3u"))
        assertTrue(LiveDolbyRules.isLiveSourceKind(" LIVE_TXT "))
        assertFalse(LiveDolbyRules.isLiveSourceKind("CMS"))
        assertFalse(LiveDolbyRules.isLiveSourceKind("PYTHON"))
        assertFalse(LiveDolbyRules.isLiveSourceKind(null))
        assertFalse(LiveDolbyRules.isLiveSourceKind(""))
    }

    @Test fun dolbyMimeAndCodecs() {
        assertTrue(LiveDolbyRules.isDolbyAudio("audio/ac3", null))
        assertTrue(LiveDolbyRules.isDolbyAudio("audio/eac3", null))
        assertTrue(LiveDolbyRules.isDolbyAudio("audio/vnd.dolby.ddplus", null))
        assertTrue(LiveDolbyRules.isDolbyAudio(null, "ac-3"))
        assertTrue(LiveDolbyRules.isDolbyAudio("audio/mp4", "ec-3"))
        assertTrue(LiveDolbyRules.isDolbyAudio(null, "hvc1, ac-3"))
        assertFalse(LiveDolbyRules.isDolbyAudio("audio/mp4a-latm", "mp4a.40.2"))
        assertFalse(LiveDolbyRules.isDolbyAudio("audio/opus", "opus"))
        assertFalse(LiveDolbyRules.isDolbyAudio(null, null))
        assertFalse(LiveDolbyRules.isDolbyAudio(null, "xac3"))
    }

    private fun track(mime: String, supported: Boolean, selected: Boolean) =
        LiveDolbyRules.AudioTrackInfo(mime, null, supported, selected)

    @Test fun switchOnlyWhenDolbySilent() {
        // 只有杜比且不受支持/未选中 = 无声，切 IJK。
        assertTrue(LiveDolbyRules.shouldSwitchToIjkForDolby(
            listOf(track("audio/eac3", supported = false, selected = false)), false))
        assertTrue(LiveDolbyRules.shouldSwitchToIjkForDolby(
            listOf(track("audio/ac3", supported = false, selected = true)), false))
        // 杜比受支持且已选中 = 能出声，不切。
        assertFalse(LiveDolbyRules.shouldSwitchToIjkForDolby(
            listOf(track("audio/eac3", supported = true, selected = true)), false))
        // 有受支持 AAC 备选（已选中出声）不切。
        assertFalse(LiveDolbyRules.shouldSwitchToIjkForDolby(listOf(
            track("audio/eac3", supported = false, selected = false),
            track("audio/mp4a-latm", supported = true, selected = true)), false))
        // 有受支持备选但用户手动选了杜比：尊重选择不切。
        assertFalse(LiveDolbyRules.shouldSwitchToIjkForDolby(listOf(
            track("audio/eac3", supported = false, selected = true),
            track("audio/mp4a-latm", supported = true, selected = false)), false))
        // 无杜比 / 无音轨 / 用户禁用音轨：不切。
        assertFalse(LiveDolbyRules.shouldSwitchToIjkForDolby(
            listOf(track("audio/mp4a-latm", supported = false, selected = false)), false))
        assertFalse(LiveDolbyRules.shouldSwitchToIjkForDolby(emptyList(), false))
        assertFalse(LiveDolbyRules.shouldSwitchToIjkForDolby(
            listOf(track("audio/eac3", supported = false, selected = false)), true))
    }
}
