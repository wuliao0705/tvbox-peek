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
    fun loopbackGatewaySegmentsBypassCache() {
        // B站/油管 DASH 分片走本机网关 /webResource 子区间 Range：
        // 绕磁盘缓存直连，避免 CacheDataSource span 层拖死双轨分片。
        assertTrue(PlaybackDiskCache.shouldBypassCache(
            "http://127.0.0.1:9978/webResource/abc123/media"))
        assertTrue(PlaybackDiskCache.shouldBypassCache(
            "http://localhost:9978/relay/abc123/media"))
        assertTrue(PlaybackDiskCache.isLoopbackGatewayUrl(
            "http://127.0.0.1:9978/webResource?url=https%3A%2F%2Fcdn.example.com%2Fa.mp4"))
        // query 里带 127.0.0.1 的远程地址不是本机网关，不绕缓存。
        assertFalse(PlaybackDiskCache.isLoopbackGatewayUrl(
            "https://cdn.example.com/a.mp4?from=127.0.0.1"))
        assertFalse(PlaybackDiskCache.shouldBypassCache(
            "https://cdn.example.com/a/seg001.ts"))
    }

    @Test
    fun ioUnspecifiedGetsHumanDiagnosis() {
        val text = PlaybackErrorText.humanReason("ERROR_CODE_IO_UNSPECIFIED")
        assertTrue(text.contains("分片"))
        assertTrue(text.contains("备用线路"))
        // 根因摘要脱敏：URL/token 不进诊断文案。
        val cause = PlaybackErrorText.sanitizeCause(
            "SocketTimeoutException: https://cdn.example.com/a.mp4?token=secret123 timeout")
        assertFalse(cause.contains("secret123"))
        assertFalse(cause.contains("cdn.example.com"))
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
