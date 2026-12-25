package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.PlaybackHealthRules
import org.junit.Assert.assertEquals
import org.junit.Test

/** 播放数据网速/缓冲健康（2026-12-25 功能升级）：只认真实缓冲与估计。 */
class PlaybackHealthRulesTest {

    @Test fun bufferedAheadClampsToTailAndNonNegative() {
        assertEquals(20_000L, PlaybackHealthRules.bufferedAheadMs(50_000, 30_000, 120_000))
        // 缓冲位置越过片尾只算到片尾。
        assertEquals(10_000L, PlaybackHealthRules.bufferedAheadMs(200_000, 110_000, 120_000))
        // 回退/未知不出现负余量。
        assertEquals(0L, PlaybackHealthRules.bufferedAheadMs(10_000, 30_000, 120_000))
        // 直播时长未知：原样算前方余量。
        assertEquals(8_000L, PlaybackHealthRules.bufferedAheadMs(38_000, 30_000, -1))
    }

    @Test fun healthLabelTiersAndStates() {
        val ready = PlaybackHealthRules.STATE_READY
        assertEquals("健康 · 前方 20 秒", PlaybackHealthRules.healthLabel(ready, 20_000))
        assertEquals("正常 · 前方 8 秒", PlaybackHealthRules.healthLabel(ready, 8_000))
        assertEquals("偏低 · 前方仅 2 秒", PlaybackHealthRules.healthLabel(ready, 2_000))
        assertEquals("无缓冲余量 · 网络波动即卡", PlaybackHealthRules.healthLabel(ready, 0))
        assertEquals("缓冲中 · 前方已缓冲 3 秒",
            PlaybackHealthRules.healthLabel(PlaybackHealthRules.STATE_BUFFERING, 3_000))
        assertEquals("已播完",
            PlaybackHealthRules.healthLabel(PlaybackHealthRules.STATE_ENDED, 0))
        assertEquals("尚未就绪",
            PlaybackHealthRules.healthLabel(PlaybackHealthRules.STATE_IDLE, 0))
        assertEquals("1 分 30 秒", PlaybackHealthRules.aheadLabel(90_000))
    }

    @Test fun bandwidthLabelNeverInventsNumbers() {
        assertEquals("该内核不提供网速估计", PlaybackHealthRules.bandwidthLabel(null))
        assertEquals("尚未测得", PlaybackHealthRules.bandwidthLabel(0))
        assertEquals("约 8.5 Mbps", PlaybackHealthRules.bandwidthLabel(8_500_000))
        assertEquals("约 640 kbps", PlaybackHealthRules.bandwidthLabel(640_000))
    }
}
