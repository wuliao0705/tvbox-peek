package io.legado.app.ui.main.bookshelf

import io.legado.app.data.dao.BookShelfDisplay
import io.legado.app.ui.main.bookshelf.compose.BookshelfBookItemUi
import io.legado.app.ui.main.bookshelf.compose.YingzhouReaderShelfLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YingzhouReaderShelfLayoutTest {

    private fun book(
        url: String,
        durChapterTime: Long,
        durChapterIndex: Int = 0,
        totalChapterNum: Int = 100
    ) = BookshelfBookItemUi(
        display = BookShelfDisplay(
            bookUrl = url,
            origin = "origin",
            originName = "源",
            name = "书$url",
            author = "作者",
            intro = null,
            customIntro = null,
            customTag = null,
            coverUrl = null,
            customCoverUrl = null,
            type = 0,
            group = 0L,
            latestChapterTitle = null,
            latestChapterTime = 0L,
            lastCheckCount = 0,
            totalChapterNum = totalChapterNum,
            durChapterTitle = "第${durChapterIndex + 1}章",
            durChapterIndex = durChapterIndex,
            durChapterTime = durChapterTime,
            canUpdate = true,
            order = 0,
            readConfig = null
        ),
        isUpdating = false,
        unreadCount = 0,
        hasNewChapter = false,
        tags = emptyList(),
        lastUpdateText = null
    )

    @Test
    fun `continue card picks most recently read and dedups from rest`() {
        val items = listOf(
            book("a", durChapterTime = 100L),
            book("b", durChapterTime = 300L),
            book("c", durChapterTime = 200L)
        )
        val partition = YingzhouReaderShelfLayout.partition(items)
        assertEquals("book:b", partition.continueItem?.key)
        assertEquals(listOf("book:a", "book:c"), partition.rest.map { it.key })
        assertEquals(3, partition.bookCount)
        assertEquals(0, partition.folderCount)
    }

    @Test
    fun `no hero when never read or single book`() {
        val neverRead = YingzhouReaderShelfLayout.partition(
            listOf(book("a", 0L), book("b", 0L))
        )
        assertNull(neverRead.continueItem)
        assertEquals(2, neverRead.rest.size)

        val single = YingzhouReaderShelfLayout.partition(listOf(book("a", 999L)))
        assertNull(single.continueItem)
        assertEquals(1, single.rest.size)
    }

    @Test
    fun `progress is real and null when total unknown`() {
        assertEquals(50, YingzhouReaderShelfLayout.progressPercent(50, 101))
        assertEquals(0, YingzhouReaderShelfLayout.progressPercent(0, 101))
        assertEquals(100, YingzhouReaderShelfLayout.progressPercent(999, 101))
        assertNull(YingzhouReaderShelfLayout.progressPercent(3, 0))
        assertNull(YingzhouReaderShelfLayout.progressPercent(0, 1))
        assertTrue(
            YingzhouReaderShelfLayout.progressFraction(25, 101)!! in 0.24f..0.26f
        )
    }
}
