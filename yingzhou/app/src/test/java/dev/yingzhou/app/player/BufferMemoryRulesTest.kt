package dev.yingzhou.app.player

import dev.yingzhou.app.player.kernel.BufferPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化56-路D：三内核缓冲字节上限 + 内存紧张回收分级锁定。 */
class BufferMemoryRulesTest {

    private val mib = 1024 * 1024

    @Test fun exoByteCapsByPresetLiveLowRam() {
        assertEquals(32 * mib, BufferMemoryRules.exoTargetBufferBytes(BufferPreset.QUICK, false, false))
        assertEquals(48 * mib, BufferMemoryRules.exoTargetBufferBytes(BufferPreset.BALANCED, false, false))
        assertEquals(64 * mib, BufferMemoryRules.exoTargetBufferBytes(BufferPreset.STABLE, false, false))
        // 直播不随点播预设放大，固定小档追边缘。
        for (preset in BufferPreset.entries) {
            assertEquals(24 * mib, BufferMemoryRules.exoTargetBufferBytes(preset, true, false))
        }
        // 低内存机统一减半（与图片/磁盘缓存同口径）。
        for (preset in BufferPreset.entries) for (live in listOf(false, true)) {
            assertEquals(
                BufferMemoryRules.exoTargetBufferBytes(preset, live, false) / 2,
                BufferMemoryRules.exoTargetBufferBytes(preset, live, true),
            )
        }
    }

    @Test fun byteCapNeverStarvesHighBitrate() {
        // 25Mbps 高码率下字节上限折算时长须远超 rebuffer 门槛，
        // 否则封顶反而制造反复卡顿。
        for (preset in BufferPreset.entries) {
            val ms = BufferMemoryRules.bufferedMsAtBitrate(
                BufferMemoryRules.exoTargetBufferBytes(preset, false, false).toLong(),
                25_000_000L,
            )
            assertTrue("$preset 高码率缓冲时长 $ms 应 >= rebuffer×4",
                ms >= preset.rebufferMs * 4L)
        }
        // 低码率弱网（2Mbps）字节上限对应时长远超 maxMs：
        // 弱网档攒 90s 只需约 22MB，不被 64MB 上限截断。
        val stableLowBitrateMs = BufferMemoryRules.bufferedMsAtBitrate(
            BufferMemoryRules.exoTargetBufferBytes(BufferPreset.STABLE, false, false).toLong(),
            2_000_000L,
        )
        assertTrue(stableLowBitrateMs > BufferPreset.STABLE.maxMs)
        assertEquals(0L, BufferMemoryRules.bufferedMsAtBitrate(1024, 0))
    }

    @Test fun mpvCapsReplaceHugeDefaults() {
        // mpv 默认 demuxer-max-bytes 150MiB / back 50MiB，必须被封顶压下。
        for (preset in BufferPreset.entries) for (live in listOf(false, true)) {
            assertTrue(BufferMemoryRules.mpvDemuxerMaxBytes(preset, live, false) <= 64L * mib)
            assertTrue(BufferMemoryRules.mpvDemuxerMaxBackBytes(preset, live, false) <= 16L * mib)
            assertEquals(
                BufferMemoryRules.mpvDemuxerMaxBytes(preset, live, false) / 2,
                BufferMemoryRules.mpvDemuxerMaxBytes(preset, live, true),
            )
        }
        assertEquals(5, BufferMemoryRules.mpvReadaheadSecs(BufferPreset.QUICK, false))
        assertEquals(15, BufferMemoryRules.mpvReadaheadSecs(BufferPreset.STABLE, true))
    }

    @Test fun ijkCapsByPresetLiveLowRam() {
        assertEquals(15 * mib, BufferMemoryRules.ijkMaxBufferBytes(BufferPreset.QUICK, false, false))
        assertEquals(25 * mib, BufferMemoryRules.ijkMaxBufferBytes(BufferPreset.BALANCED, false, false))
        assertEquals(40 * mib, BufferMemoryRules.ijkMaxBufferBytes(BufferPreset.STABLE, false, false))
        assertEquals(10 * mib, BufferMemoryRules.ijkMaxBufferBytes(BufferPreset.STABLE, true, false))
        assertEquals(20 * mib, BufferMemoryRules.ijkMaxBufferBytes(BufferPreset.STABLE, false, true))
    }

    @Test fun trimMemoryLevels() {
        // 切后台不清（回前台还要用），轻度通知不清。
        assertEquals(MemoryTrimRules.Action.NONE,
            MemoryTrimRules.action(MemoryTrimRules.UI_HIDDEN))
        assertEquals(MemoryTrimRules.Action.NONE,
            MemoryTrimRules.action(MemoryTrimRules.RUNNING_MODERATE))
        // 前台紧张/后台压力清短缓存。
        assertEquals(MemoryTrimRules.Action.LIGHT,
            MemoryTrimRules.action(MemoryTrimRules.RUNNING_LOW))
        assertEquals(MemoryTrimRules.Action.LIGHT,
            MemoryTrimRules.action(MemoryTrimRules.BACKGROUND))
        // 危急全清（含阅读图片内存层）。
        assertEquals(MemoryTrimRules.Action.FULL,
            MemoryTrimRules.action(MemoryTrimRules.RUNNING_CRITICAL))
        assertEquals(MemoryTrimRules.Action.FULL,
            MemoryTrimRules.action(MemoryTrimRules.MODERATE))
        assertEquals(MemoryTrimRules.Action.FULL,
            MemoryTrimRules.action(MemoryTrimRules.COMPLETE))
    }
}
