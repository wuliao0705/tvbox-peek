package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** wave96 细节池 P0 一批（J 组）：短视频续播/预载空间/无效淘汰/m3u8 直播与同 URI。 */
class DetailPoolP0Test {

    @Test fun shortVideoNotFinishedAtZero() {
        val urls = listOf("a", "b")
        // 12 秒视频进度 0：打开本集，不跳下一集
        val at0 = PlaybackChainRules.resumeDecision(urls, 0, 0L, 12_000L)
        assertEquals(0, at0.episodeIndex)
        assertFalse(at0.finishedAdvance)
        // 6 秒：续播本集
        val at6 = PlaybackChainRules.resumeDecision(urls, 0, 6_000L, 12_000L)
        assertEquals(0, at6.episodeIndex)
        assertTrue(at6.continuing)
        assertEquals(6_000L, at6.positionMs)
        // 11 秒：算看完，推进下一集
        val at11 = PlaybackChainRules.resumeDecision(urls, 0, 11_000L, 12_000L)
        assertEquals(1, at11.episodeIndex)
        assertTrue(at11.finishedAdvance)
    }

    @Test fun preloadUnknownOrNoSpaceDisabled() {
        val base = PreloadPolicy.Input(
            PreloadPolicy.Network.WIFI, remainingMs = 60_000, upcomingCount = 3)
        assertFalse(PreloadPolicy.decide(base.copy(cacheFreeBytes = 0L)).enabled)
        assertFalse(PreloadPolicy.decide(base.copy(cacheFreeBytes = -1L)).enabled)
        assertFalse(PreloadPolicy.decide(base.copy(cacheFreeBytes = 1024L)).enabled)
        assertTrue(PreloadPolicy.decide(
            base.copy(cacheFreeBytes = 512L * 1024 * 1024)).enabled)
    }

    @Test fun evictionsRefuseFutileDelete() {
        val mb = 1024L * 1024
        val entries = listOf(
            DownloadCachePolicy.Entry("pinned", 90 * mb, 0, pinned = true),
            DownloadCachePolicy.Entry("normal", 10 * mb, 1),
        )
        val plan = DownloadCachePolicy.evictionPlan(entries, 100 * mb, incomingBytes = 20 * mb)
        assertEquals(10 * mb, plan.shortageBytes)
        assertEquals(90 * mb, plan.pinnedBytes)
        assertTrue(plan.victims.isEmpty())
        assertTrue(DownloadCachePolicy.evictions(entries, 100 * mb, 20 * mb).isEmpty())
        // 装得下时照常淘汰最旧
        assertEquals(listOf("normal"),
            DownloadCachePolicy.evictions(entries, 100 * mb, incomingBytes = 5 * mb))
    }

    @Test fun m3u8LiveWithoutEndlistUntouched() {
        val main = (1..20).joinToString("\n") {
            "#EXTINF:10.0,\nhttps://cdn.example.com/v/seg$it.ts"
        }
        val live = "#EXTM3U\n#EXTINF:3.0,\nhttps://ads.other.com/ad/pre.ts\n" + main + "\n"
        assertEquals(live, M3u8AdFilter.filter(live))
    }

    @Test fun m3u8ByteRangeUntouched() {
        val body = (1..8).joinToString("\n") {
            "#EXTINF:10.0,\n#EXT-X-BYTERANGE:1000@${it * 1000}\nhttps://cdn.example.com/v/movie.ts"
        }
        val playlist = "#EXTM3U\n#EXTINF:3.0,\n#EXT-X-BYTERANGE:500@0\n" +
            "https://ads.other.com/ad/pre.ts\n" + body + "\n#EXT-X-ENDLIST\n"
        assertEquals(playlist, M3u8AdFilter.filter(playlist))
    }

    @Test fun m3u8SameUriOnlyAdSegmentRemoved() {
        // 同一 URI 出现两次：只有短广告段被删，正常段保留
        val main = (1..8).joinToString("\n") {
            "#EXTINF:10.0,\nhttps://cdn.example.com/v/seg$it.ts"
        }
        val playlist = "#EXTM3U\n" + main +
            "\n#EXTINF:10.0,\nhttps://ads.other.com/ad/pre.ts" +
            "\n#EXTINF:3.0,\nhttps://ads.other.com/ad/pre.ts\n#EXT-X-ENDLIST\n"
        val filtered = M3u8AdFilter.filter(playlist)
        assertEquals(1, filtered.split("ads.other.com").size - 1)
        assertTrue("seg8.ts" in filtered)
    }
}
