package dev.yingzhou.app.reader

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PyBookDetailRulesTest {
    private fun groups(url: String) = listOf(PlayGroup("正文", listOf(Episode("第1章", url))))

    @Test fun novelProtocolIsBookNotFilm() {
        val form = PyBookDetailRules.form(Vod(vodName = "书"), groups("novel://{}"))
        assertEquals(PyBookDetailRules.Form.NOVEL, form)
        assertEquals("章节目录", PyBookDetailRules.directoryTitle(form))
        assertEquals("章", PyBookDetailRules.unit(form))
    }

    @Test fun picsProtocolIsComic() {
        val form = PyBookDetailRules.form(Vod(vodName = "漫"), groups("pics://[]"))
        assertEquals(PyBookDetailRules.Form.COMIC, form)
        assertEquals("漫画目录", PyBookDetailRules.directoryTitle(form))
        assertEquals("话", PyBookDetailRules.unit(form))
    }

    @Test fun videoStaysFilm() {
        val form = PyBookDetailRules.form(Vod(vodName = "剧"), groups("https://a/b.m3u8"))
        assertEquals(PyBookDetailRules.Form.FILM, form)
        assertTrue(!PyBookDetailRules.isBook(form))
    }

    @Test fun opaqueComicTokensStillComic() {
        val g = listOf(PlayGroup("A漫", listOf(
            Episode("开始阅读", "token1"), Episode("第1话-俏丽女", "token2"))))
        assertEquals(PyBookDetailRules.Form.COMIC,
            PyBookDetailRules.form(Vod(vodName = "男人配额制"), g))
    }

    @Test fun chapterLabelUsesHua() {
        assertEquals("第1话", PyBookDetailRules.chapterLabel(
            PyBookDetailRules.Form.COMIC, 0, "开始阅读"))
        assertEquals("第1话 · 俏丽女", PyBookDetailRules.chapterLabel(
            PyBookDetailRules.Form.COMIC, 1, "第1话-俏丽女"))
    }

    @Test fun readLabelNeverSaysPlay() {
        assertEquals("继续阅读 · 第3话",
            PyBookDetailRules.readLabel(PyBookDetailRules.Form.COMIC, true, "第3话"))
        assertEquals("开始阅读",
            PyBookDetailRules.readLabel(PyBookDetailRules.Form.NOVEL, false, ""))
    }
}
