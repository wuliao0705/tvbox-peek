package dev.yingzhou.app.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MagnetPlayTest {

    private val hex = "0123456789abcdef0123456789abcdef01234567"

    @Test fun `磁力hex解析含dn与tracker`() {
        val info = MagnetLink.parse(
            "magnet:?xt=urn:btih:$hex&dn=%E7%94%B5%E5%BD%B1.mkv&tr=udp%3A%2F%2Ftracker.example%3A80&xl=12345")!!
        assertEquals(hex, info.infoHashV1Hex)
        assertEquals("电影.mkv", info.displayName)
        assertEquals(listOf("udp://tracker.example:80"), info.trackers)
        assertEquals(12345L, info.exactLength)
        assertEquals(hex, info.cacheKey)
    }

    @Test fun `磁力base32归一为hex`() {
        val info = MagnetLink.parse("magnet:?xt=urn:btih:AERUKZ4JVPG66AJDIVTYTK6N54ASGRLH")!!
        assertEquals(hex, info.infoHashV1Hex)
    }

    @Test fun `磁力v2与混合种子`() {
        val v2 = "1220" + "ab".repeat(32)
        val pure = MagnetLink.parse("magnet:?xt=urn:btmh:$v2")!!
        assertNull(pure.infoHashV1Hex)
        assertEquals("ab".repeat(32), pure.infoHashV2Hex)
        assertTrue(pure.cacheKey.startsWith("v2-"))
        val hybrid = MagnetLink.parse("magnet:?xt=urn:btih:$hex&xt=urn:btmh:$v2")!!
        assertEquals(hex, hybrid.infoHashV1Hex)
        assertNotNull(hybrid.infoHashV2Hex)
    }

    @Test fun `非法磁力拒绝并给具体原因`() {
        assertNull(MagnetLink.parse("magnet:?xt=urn:btih:xyz"))
        assertNull(MagnetLink.parse("magnet:?dn=only-name"))
        assertNull(MagnetLink.parse("https://example.com/a.mkv"))
        assertTrue(MagnetLink.errorMessage("magnet:?xt=urn:btih:xyz").contains("infohash"))
        assertTrue(MagnetLink.errorMessage("ed2k://|file|a.mkv|1|ABC|/").contains("无效"))
    }

    @Test fun `整段文本抽取合法磁力`() {
        val text = "分享给你 magnet:?xt=urn:btih:$hex&dn=x 好看"
        assertEquals("magnet:?xt=urn:btih:$hex&dn=x", MagnetLink.extract(text))
        assertNull(MagnetLink.extract("magnet:?xt=urn:btih:bad"))
    }

    @Test fun `thunder解内层与识别分流`() {
        val thunder = "thunder://QUFtYWduZXQ6P3h0PXVybjpidGloOjAxMjM0NTY3ODlhYmNkZWYwMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1NjdaWg=="
        assertEquals("magnet:?xt=urn:btih:$hex", MagnetLink.decodeThunder(thunder))
        val hit = PushRecognizer.recognize(thunder)!!
        assertEquals(PushMode.MAGNET, hit.mode)
        assertEquals("magnet:?xt=urn:btih:$hex", hit.extracted)
    }

    @Test fun `ed2k合法路由磁力模式非法报格式`() {
        val ok = PushRecognizer.recognize(
            "ed2k://|file|movie.mkv|123|0123456789abcdef0123456789abcdef|/")!!
        assertEquals(PushMode.MAGNET, ok.mode)
        assertTrue(ok.reason.contains("movie.mkv"))
        val bad = PushRecognizer.recognize("ed2k://|file|movie.mkv|123|ABCDEF|/")!!
        assertTrue(bad.reason.contains("格式无效"))
    }

    @Test fun `种子文件嗅探`() {
        val good = ("d8:announce12:http://x/ann4:infod6:lengthi123e4:name5:a.mkv" +
            "12:piece lengthi16384e6:pieces20:01234567890123456789ee").toByteArray()
        assertTrue(MagnetLink.isTorrentBytes(good))
        assertFalse(MagnetLink.isTorrentBytes("not a torrent at all, plain text here".toByteArray()))
        assertFalse(MagnetLink.isTorrentBytes(ByteArray(0)))
    }

    @Test fun `磁力状态文案含进度速度peers`() {
        val text = TorrentStatus(0.42f, 1536 * 1024, peers = 12, seeds = 3).text()
        assertTrue(text.contains("42%"))
        assertTrue(text.contains("1.5 MB/s"))
        assertTrue(text.contains("12 个连接"))
        assertTrue(TorrentStatus(1f, 0, 0, finished = true).text().contains("已下载完成"))
    }

    @Test fun `缓存清理跳过活动目录`() {
        val root = Files.createTempDirectory("torrent-cache-test").toFile()
        try {
            val active = File(root, "active").apply { mkdirs() }
            File(active, "a.mkv").writeBytes(ByteArray(100))
            val stale = File(root, "stale").apply { mkdirs() }
            File(stale, "b.mkv").writeBytes(ByteArray(50))
            assertEquals(150L, TorrentCacheManager.totalBytes(root))
            val freed = TorrentCacheManager.clear(root, setOf("active"))
            assertEquals(50L, freed)
            assertTrue(active.exists())
            assertFalse(stale.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun `Range解析后缀与越界`() {
        assertEquals(0L to 99L, TorrentRangeServer.byteRange(null, 100))
        assertEquals(10L to 99L, TorrentRangeServer.byteRange("bytes=10-", 100))
        assertEquals(90L to 99L, TorrentRangeServer.byteRange("bytes=-10", 100))
        assertEquals(0L to 99L, TorrentRangeServer.byteRange("bytes=0-999", 100))
        assertNull(TorrentRangeServer.byteRange("bytes=100-", 100))
        assertNull(TorrentRangeServer.byteRange("bytes=50-40", 100))
        assertNull(TorrentRangeServer.byteRange("items=0-1", 100))
    }

    @Test fun `无tracker磁力补公共tracker且不重复`() {
        val bare = "magnet:?xt=urn:btih:$hex&dn=Big+Buck+Bunny"
        val enriched = MagnetLink.withPublicTrackers(bare)
        val parsed = MagnetLink.parse(enriched)!!
        assertEquals(hex, parsed.infoHashV1Hex)
        assertTrue(parsed.trackers.size >= 10)
        assertTrue(parsed.trackers.any { it.contains("opentrackr") })
        // 再补一次不重复
        assertEquals(parsed.trackers.size,
            MagnetLink.parse(MagnetLink.withPublicTrackers(enriched))!!.trackers.size)
        // 非法磁力原样返回
        assertEquals("magnet:?xt=urn:btih:bad", MagnetLink.withPublicTrackers("magnet:?xt=urn:btih:bad"))
    }

    @Test fun `Big Buck Bunny无tracker磁力补齐tracker可解析`() {
        val bbb = "magnet:?xt=urn:btih:08ada5a7a6183aae1e09d831df6748d566095a10&dn=Big+Buck+Bunny"
        val info = MagnetLink.parse(bbb)!!
        assertEquals("08ada5a7a6183aae1e09d831df6748d566095a10", info.infoHashV1Hex)
        assertEquals("Big+Buck+Bunny", info.displayName)
        assertTrue(info.trackers.isEmpty())
        val enriched = MagnetLink.withPublicTrackers(bbb)
        val parsed = MagnetLink.parse(enriched)!!
        assertEquals(info.infoHashV1Hex, parsed.infoHashV1Hex)
        assertTrue("tracker 数=${'$'}{parsed.trackers.size}", parsed.trackers.size >= 15)
        assertTrue(parsed.trackers.any { it.startsWith("udp://") })
        assertTrue(parsed.trackers.any { it.startsWith("http") })
    }

    @Test fun `Range解析容忍空格与多段`() {
        assertEquals(0L to 99L, TorrentRangeServer.byteRange("bytes=0-99,200-299", 1000))
        assertEquals(10L to 99L, TorrentRangeServer.byteRange(" bytes = 10 - 99 ", 1000))
        assertEquals(900L to 999L, TorrentRangeServer.byteRange("bytes=-100", 1000))
    }

    @Test fun `字节格式化`() {
        assertEquals("512 B", TorrentCacheManager.formatBytes(512))
        assertEquals("1.5 KB", TorrentCacheManager.formatBytes(1536))
        assertEquals("2.00 GB", TorrentCacheManager.formatBytes(2L * 1024 * 1024 * 1024))
    }

    @Test fun `磁力细节加号不解空格冲突hash拒绝尾标点`() {
        val h = "0123456789abcdef0123456789abcdef01234567"
        val info = MagnetLink.parse("magnet:?xt=urn:btih:$h&dn=A+B%20C&xl=-5&tr=udp://a/announce&tr=udp://a/announce")!!
        assertEquals("A+B C", info.displayName)
        assertEquals(0L, info.exactLength)
        assertEquals(1, info.trackers.size)
        // 两个不同 v1 hash 是拼坏链接
        val other = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        assertEquals(null, MagnetLink.parse("magnet:?xt=urn:btih:$h&xt=urn:btih:$other"))
        // 整段文案尾标点不进链接
        assertEquals("magnet:?xt=urn:btih:$h",
            MagnetLink.extract("看这个（magnet:?xt=urn:btih:$h）。"))
        // tracker 补在 fragment 之前
        val withTr = MagnetLink.withPublicTrackers("magnet:?xt=urn:btih:$h#frag")
        assertTrue(withTr.indexOf("&tr=") < withTr.indexOf("#frag"))
        assertTrue(MagnetLink.errorMessage("").isNotBlank())
        assertTrue(MagnetLink.errorMessage("thunder://!!!").isNotBlank())
    }
}
