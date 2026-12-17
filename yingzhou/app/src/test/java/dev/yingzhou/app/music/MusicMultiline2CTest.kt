package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** C组第二轮：逐字歌词标签 / 翻译不重复挂 / 封面 https 候选（纯逻辑）。 */
class MusicMultiline2CTest {

    @Test fun wordTagsStrippedFromLyricText() {
        val lines = LrcParser.parse(
            "[00:01.00]<00:01.00>你<00:01.50>好<00:02.00>世界\n[00:05.00]第二行")
        assertEquals(2, lines.size)
        assertEquals("你好世界", lines[0].text)
        assertEquals("第二行", lines[1].text)
    }

    @Test fun translationLineNotReusedForTwoOriginals() {
        // 两行原文都在同一翻译行 1 秒内：翻译只挂最近的一行。
        val merged = LrcParser.merge(
            "[00:10.00]甲\n[00:10.60]乙",
            "[00:10.10]hello")
        assertEquals("hello", merged[0].translation)
        assertEquals("", merged[1].translation)
    }

    @Test fun translationNearestWithinOneSecond() {
        val merged = LrcParser.merge(
            "[00:10.00]甲\n[00:20.00]乙",
            "[00:19.40]world\n[00:30.00]far")
        assertEquals("", merged[0].translation)
        assertEquals("world", merged[1].translation)
    }

    @Test fun httpCoverTriesHttpsFirstThenFallsBack() {
        val c = MusicCover.candidates("http://img.example.com/a.jpg")
        assertEquals(
            listOf("https://img.example.com/a.jpg",
                "http://img.example.com/a.jpg"), c)
    }

    @Test fun bareUrlPicResponseParsed() {
        assertEquals("https://img.example.com/a.jpg",
            MusicCover.parsePicResponse("https://img.example.com/a.jpg"))
        assertEquals("https://img.example.com/a.jpg",
            MusicCover.parsePicResponse("{\"picUrl\":\"https://img.example.com/a.jpg\"}"))
        assertEquals("", MusicCover.parsePicResponse(""))
        assertEquals("", MusicCover.parsePicResponse("null"))
    }

    @Test fun httpsCoverNotDuplicated() {
        val c = MusicCover.candidates(
            "https://img.example.com/a.jpg", "https://img.example.com/a.jpg", "")
        assertEquals(listOf("https://img.example.com/a.jpg"), c)
        assertTrue(MusicCover.candidates(null, "null").isEmpty())
    }

    @Test fun shuffleAutoSkipsFailedIndices() {
        // 队列 4 首、当前 0、1 与 2 已失败：自动随机只能去 3。
        assertEquals(3, MusicQueueNav.nextIndex(4, 0,
            MusicRepeatMode.SHUFFLE, auto = true, { 0 }, setOf(1, 2)))
        // 全部候选都失败过：停，不重复抽。
        assertEquals(-1, MusicQueueNav.nextIndex(3, 0,
            MusicRepeatMode.SHUFFLE, auto = true, { 0 }, setOf(1, 2)))
        // 手动下一首不受失败排除影响。
        assertEquals(1, MusicQueueNav.nextIndex(4, 0,
            MusicRepeatMode.SEQUENCE, auto = false, { 0 }, setOf(1)))
    }

    @Test fun songKeyNoPipeCollision() {
        val a = MusicSong(id = "d", title = "t", pluginId = "a|b", source = "c")
        val b = MusicSong(id = "d", title = "t", pluginId = "a", source = "b|c")
        assertNotEquals(a.key, b.key)
    }

    @Test fun titleOnlyLyricNotUsableAndBlankLineNotCoverText() {
        assertTrue(!MusicLyric(raw = "[ti:歌名]\n[ar:歌手]").hasTimedLines)
        assertTrue(MusicLyric(raw = "[00:01.00]正文").hasTimedLines)
        val lines = LrcParser.parse("[00:10.00]正文\n[00:10.00]\n[00:20.00]")
        assertEquals("正文", lines[0].text)
        assertEquals(2, lines.size) // 同刻空行丢弃，间奏空行保留
    }
}
