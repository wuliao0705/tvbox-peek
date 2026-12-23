package io.legado.app.ui.book.toc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YingzhouTocLayoutTest {

    @Test
    fun `header meta shows real counts only`() {
        assertEquals(
            "共 1234 章",
            YingzhouTocLayout.headerMeta(false, 1234, 0, "", 1234)
        )
        assertNull(YingzhouTocLayout.headerMeta(false, 0, 0, "", 0))
        assertEquals(
            "共 3 条",
            YingzhouTocLayout.headerMeta(true, 1234, 3, "", 3)
        )
        assertNull(YingzhouTocLayout.headerMeta(true, 1234, 0, "", 0))
    }

    @Test
    fun `header meta shows search hits including zero`() {
        assertEquals(
            "找到 2 章",
            YingzhouTocLayout.headerMeta(false, 1234, 0, "决战", 2)
        )
        assertEquals(
            "找到 0 章",
            YingzhouTocLayout.headerMeta(false, 1234, 0, "不存在", 0)
        )
        assertEquals(
            "找到 0 条",
            YingzhouTocLayout.headerMeta(true, 0, 5, "不存在", 0)
        )
    }

    @Test
    fun `progress percent clamps and is null when unknown`() {
        assertEquals(0, YingzhouTocLayout.progressPercent(0, 101))
        assertEquals(50, YingzhouTocLayout.progressPercent(50, 101))
        assertEquals(100, YingzhouTocLayout.progressPercent(999, 101))
        assertNull(YingzhouTocLayout.progressPercent(0, 1))
        assertNull(YingzhouTocLayout.progressPercent(0, 0))
    }

    @Test
    fun `chapter index label is one based and skips volumes`() {
        assertEquals("1", YingzhouTocLayout.chapterIndexLabel(0, isVolume = false))
        assertEquals("1234", YingzhouTocLayout.chapterIndexLabel(1233, isVolume = false))
        assertNull(YingzhouTocLayout.chapterIndexLabel(0, isVolume = true))
        assertNull(YingzhouTocLayout.chapterIndexLabel(-1, isVolume = false))
    }
}
