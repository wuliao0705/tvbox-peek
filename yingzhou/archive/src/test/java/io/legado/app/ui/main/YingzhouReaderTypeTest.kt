package io.legado.app.ui.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化55 路E 阅读字阶：层级递减、元信息一行、简介清洗。本地未运行（无 JDK）。 */
class YingzhouReaderTypeTest {

    @Test
    fun `type scale is strictly ordered`() {
        assertTrue(YingzhouReaderType.hierarchyOrdered())
        assertTrue(YingzhouReaderType.PAGE_TITLE_SP > YingzhouReaderType.SECTION_SP)
        assertTrue(YingzhouReaderType.SECTION_SP > YingzhouReaderType.BOOK_TITLE_SP)
        assertTrue(YingzhouReaderType.BOOK_TITLE_SP > YingzhouReaderType.META_SP)
        // 行高放宽于字号，简介/书名不挤
        assertTrue(YingzhouReaderType.INTRO_LINE_SP > YingzhouReaderType.INTRO_SP * 1.4f)
        assertTrue(YingzhouReaderType.HERO_TITLE_LINE_SP > YingzhouReaderType.HERO_TITLE_SP)
    }

    @Test
    fun `meta line drops blanks and duplicates without inventing fields`() {
        assertEquals(
            "作者甲 · 连载中",
            YingzhouReaderType.metaLine(listOf(" 作者甲 ", null, "", "连载中", "作者甲"))
        )
        assertEquals("", YingzhouReaderType.metaLine(listOf(null, "  ")))
        assertEquals("已在书架", YingzhouReaderType.metaLine(listOf("已在书架")))
    }

    @Test
    fun `intro preview collapses whitespace`() {
        assertEquals(
            "第一段 第二段",
            YingzhouReaderType.cleanIntro("  第一段\n\n  第二段 \t ")
        )
        assertEquals("", YingzhouReaderType.cleanIntro(null))
    }

    @Test
    fun `cover aspect is portrait three by four`() {
        assertEquals(0.75f, YingzhouReaderType.COVER_ASPECT, 0.001f)
    }
}
