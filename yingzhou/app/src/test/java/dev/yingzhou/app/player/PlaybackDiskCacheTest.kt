package dev.yingzhou.app.player

import dev.yingzhou.app.player.kernel.BufferPreset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackDiskCacheTest {

    @Test
    fun manifestUrlsBypassCache() {
        // 清单缓存住会播过期分片：扩展名/路径段/参数内清单名都必须绕缓存。
        assertTrue(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/a/index.m3u8"))
        assertTrue(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/a/manifest.mpd?x=1"))
        assertTrue(PlaybackDiskCache.isManifestUrl("https://api.example.com/api/media/m3u8?path=a%2Findex.m3u8"))
        assertTrue(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/hls/live"))
        assertTrue(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/play?type=m3u8&id=9"))
    }

    @Test
    fun segmentUrlsUseCache() {
        assertFalse(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/a/seg001.ts"))
        assertFalse(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/a/movie.mp4"))
        assertFalse(PlaybackDiskCache.isManifestUrl("https://cdn.example.com/a/chunk.m4s?token=abc"))
    }

    @Test
    fun bufferPresetsStartFast() {
        // 起播门槛回归锁：均衡档首帧不超过 700ms，恢复门槛高于首帧防反复卡。
        assertTrue(BufferPreset.BALANCED.startMs <= 700)
        assertTrue(BufferPreset.QUICK.startMs < BufferPreset.BALANCED.startMs)
        for (preset in BufferPreset.entries) {
            assertTrue(preset.rebufferMs > preset.startMs)
            assertTrue(preset.minMs < preset.maxMs)
        }
    }
}
