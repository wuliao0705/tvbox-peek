package dev.yingzhou.app.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Ed2kLinkTest {
    private val hash = "60f9edcf592a627107e05b5be214ae62"
    private val link = "ed2k://|file|movie.mp4|5315243521|$hash|/"

    @Test fun `解析文件名大小哈希`() {
        val info = Ed2kLink.parse(link)!!
        assertEquals("movie.mp4", info.name)
        assertEquals(5315243521L, info.size)
        assertEquals(hash, info.hashHex)
        assertEquals(16, info.hashBytes.size)
        assertEquals("mp4", info.extension)
        assertEquals(547, info.partCount)
    }

    @Test fun `百分号文件名与来源分块哈希`() {
        val small = "ed2k://|file|%E7%94%B5%E5%BD%B1.mkv|1000|$hash|p=$hash|h=ABC|s=1.2.3.4:4662|/"
        val info = Ed2kLink.parse(small)!!
        assertEquals("电影.mkv", info.name)
        assertEquals(listOf(hash), info.partHashes)
        assertEquals(listOf("1.2.3.4:4662"), info.sources)
    }

    @Test fun `非法链接拒绝`() {
        assertNull(Ed2kLink.parse("ed2k://|file|a.mkv|123|ABCDEF|/"))
        assertNull(Ed2kLink.parse("ed2k://|file|a.mkv|0|$hash|/"))
        assertNull(Ed2kLink.parse("ed2k://|server|1.2.3.4|4661|/"))
        assertTrue(Ed2kLink.errorMessage("ed2k://|file|a.mkv|1|ABC|/").contains("无效"))
    }

    @Test fun `整段文本抽取与识别`() {
        val hit = PushRecognizer.recognize("分享 $link 好看")!!
        assertEquals(PushMode.MAGNET, hit.mode)
        assertEquals(link, hit.extracted)
        assertTrue(hit.reason.contains("movie.mp4"))
        assertTrue(!hit.reason.contains("暂不支持"))
    }

    @Test fun `分块优先序播放头首尾顺序`() {
        val size = Ed2kLink.PART_SIZE * 10
        val order = Ed2kLink.partPriority(size, Ed2kLink.PART_SIZE * 5)
        assertEquals(listOf(5, 6, 0, 9), order.take(4))
        assertEquals((0 until 10).toSet(), order.toSet())
        assertEquals(0, Ed2kLink.partPriority(size, 0).first())
    }

    @Test fun `MD4已知向量`() {
        assertEquals("31d6cfe0d16ae931b73c59d7e0c089c0", Md4.hex(ByteArray(0)))
        assertEquals("a448017aaf21d8525fc10ae87aa6729d", Md4.hex("abc".toByteArray()))
        assertEquals("d79e1c308aa5bbcdeea8ed63df412da9",
            Md4.hex("abcdefghijklmnopqrstuvwxyz".toByteArray()))
    }

    @Test fun `请求块窗跳过已有`() {
        val blocks = Ed2kLink.requestBlocks(Ed2kLink.BLOCK_SIZE * 10, 0) { start, _ ->
            start == 0L
        }
        assertEquals(3, blocks.size)
        assertEquals(Ed2kLink.BLOCK_SIZE, blocks.first().first)
    }
}
