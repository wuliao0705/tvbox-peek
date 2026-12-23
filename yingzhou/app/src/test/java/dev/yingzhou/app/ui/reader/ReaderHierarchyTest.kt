package dev.yingzhou.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化55 路E 阅读字阶（与 archive YingzhouReaderType 同值）。本地未运行（无 JDK）。 */
class ReaderHierarchyTest {

    @Test fun hierarchyIsStrictlyOrdered() {
        assertTrue(ReaderHierarchy.hierarchyOrdered())
        assertTrue(ReaderHierarchy.DETAIL_TITLE_SP > ReaderHierarchy.PAGE_TITLE_SP)
        assertTrue(ReaderHierarchy.CHAPTER_TITLE_COMPACT_SP > ReaderHierarchy.HERO_TITLE_SP)
        assertTrue(ReaderHierarchy.INTRO_LINE_SP > ReaderHierarchy.INTRO_SP * 1.4f)
    }

    @Test fun metaLineDropsBlanksAndDuplicates() {
        assertEquals("玄幻 · 文字",
            ReaderHierarchy.metaLine(listOf("玄幻", null, " ", "文字", "玄幻")))
        assertEquals("", ReaderHierarchy.metaLine(emptyList()))
    }

    @Test fun cleanIntroCollapsesWhitespace() {
        assertEquals("简介 一行", ReaderHierarchy.cleanIntro(" 简介\n\n 一行 "))
        assertEquals("", ReaderHierarchy.cleanIntro(null))
    }
}
