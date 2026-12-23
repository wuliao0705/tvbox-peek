package io.legado.app.ui.book.info

import io.legado.app.help.config.BookInfoQuickActionItem
import io.legado.app.help.config.BookInfoQuickActionType
import io.legado.app.ui.book.info.YingzhouBookInfoLayout.MoreAction
import io.legado.app.ui.book.info.compose.BookInfoChapterUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YingzhouBookInfoLayoutTest {

    @Test
    fun `more sheet keeps only book management and source actions`() {
        assertEquals(
            listOf(
                MoreAction.LOGIN,
                MoreAction.CUSTOM_BUTTON,
                MoreAction.EDIT_INFO,
                MoreAction.GROUP,
                MoreAction.CLOUD_ENTRY,
                MoreAction.ALLOW_UPDATE,
                MoreAction.CLEAR_CACHE
            ),
            YingzhouBookInfoLayout.moreActions(
                hasSourceLogin = true,
                hasCustomButton = true,
                hasBookSource = true
            )
        )
        // 本地书无登录/自定义/书源：只剩管理项
        assertEquals(
            listOf(
                MoreAction.EDIT_INFO,
                MoreAction.GROUP,
                MoreAction.CLOUD_ENTRY,
                MoreAction.CLEAR_CACHE
            ),
            YingzhouBookInfoLayout.moreActions(
                hasSourceLogin = false,
                hasCustomButton = false,
                hasBookSource = false
            )
        )
    }

    @Test
    fun `status strip drops shelf and read duplicates of bottom bar`() {
        val items = listOf(
            BookInfoQuickActionItem(BookInfoQuickActionType.SOURCE),
            BookInfoQuickActionItem(BookInfoQuickActionType.SHELF),
            BookInfoQuickActionItem(BookInfoQuickActionType.READ),
            BookInfoQuickActionItem(BookInfoQuickActionType.TOC),
            BookInfoQuickActionItem(BookInfoQuickActionType.TOC),
            BookInfoQuickActionItem(BookInfoQuickActionType.GALLERY, enabled = false)
        )
        assertEquals(
            listOf(BookInfoQuickActionType.SOURCE, BookInfoQuickActionType.TOC),
            YingzhouBookInfoLayout.statusStripItems(items).map { it.type }
        )
    }

    @Test
    fun `progress is real or absent`() {
        assertNull(YingzhouBookInfoLayout.progressFraction(0, 100))
        assertNull(YingzhouBookInfoLayout.progressFraction(5, 1))
        assertNull(YingzhouBookInfoLayout.progressFraction(5, 0))
        assertEquals(50, YingzhouBookInfoLayout.progressPercent(50, 101))
        assertEquals(100, YingzhouBookInfoLayout.progressPercent(999, 101))
    }

    @Test
    fun `read label distinguishes start and continue`() {
        assertEquals("开始阅读", YingzhouBookInfoLayout.readButtonLabel(0))
        assertEquals("开始阅读", YingzhouBookInfoLayout.readButtonLabel(-1))
        assertEquals("继续阅读", YingzhouBookInfoLayout.readButtonLabel(1))
    }

    @Test
    fun `chapter preview prefers current window and drops volumes`() {
        val current = listOf(
            BookInfoChapterUi(9, "卷二", isVolume = true),
            BookInfoChapterUi(10, "第十一章"),
            BookInfoChapterUi(10, "第十一章重复"),
            BookInfoChapterUi(11, "第十二章")
        )
        val head = listOf(BookInfoChapterUi(0, "第一章"))
        assertEquals(
            listOf(10, 11),
            YingzhouBookInfoLayout.chapterPreviewRows(current, head).map { it.index }
        )
        assertEquals(
            listOf(0),
            YingzhouBookInfoLayout.chapterPreviewRows(emptyList(), head).map { it.index }
        )
        assertTrue(
            YingzhouBookInfoLayout.chapterPreviewRows(current, head, limit = 1).size == 1
        )
    }
}
