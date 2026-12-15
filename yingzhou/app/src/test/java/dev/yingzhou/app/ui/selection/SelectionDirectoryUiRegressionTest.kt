package dev.yingzhou.app.ui.selection

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import org.junit.Assert.*
import org.junit.Test

class SelectionDirectoryUiRegressionTest {
    private fun episodes(n: Int) = List(n) { Episode("第${it + 1}集", "url-$it") }

    @Test fun thousandEpisodesKeepOriginalAddressWhenReversed() {
        val directory = SelectionDirectory(2, 1000)
        assertEquals(SelectionAddress(2, 36), directory.addressAt(963, true))
        assertEquals(963, directory.positionOf(SelectionAddress(2, 36), true))
        assertEquals(36, directory.positionOf(SelectionAddress(2, 36), false))
        assertEquals(9, SelectionRules.pageOf(963, 1000, 100))
    }

    @Test fun paginationIsBoundedAndHasNoInventedEpisodes() {
        assertEquals(10, SelectionRules.pageCount(1000, 100))
        assertEquals(900..999, SelectionRules.range(1000, 999, 100))
        assertEquals(0..99, SelectionRules.range(1000, -9, 100))
        assertEquals(0, SelectionRules.pageCount(0, 100))
        assertTrue(SelectionRules.range(0, 0, 100).isEmpty())
        assertEquals(0, SelectionRules.pageOf(-10, 0, 100))
        assertEquals(0, SelectionRules.pageOf(0, 1, 0))
    }

    @Test fun largeDirectoryIsAnAddressView() {
        val directory = SelectionDirectory(7, 100000)
        assertEquals(100000, directory.size)
        assertEquals(SelectionAddress(7, 99999), directory.addressAt(0, true))
        assertEquals(SelectionAddress(7, 0), directory.addressAt(99999, true))
        assertEquals(-1, directory.positionOf(SelectionAddress(8, 0), false))
    }

    @Test fun searchRetainsVolumeAndEpisodeIndices() {
        val groups = listOf(PlayGroup("上卷", episodes(1000)), PlayGroup("下卷", episodes(80)))
        val hits = SelectionRules.search(groups, "37")
        assertTrue(hits.contains(SelectionAddress(0, 36)))
        assertTrue(hits.contains(SelectionAddress(1, 36)))
        val directory = SelectionDirectory(0, 0, hits)
        hits.forEachIndexed { i, address ->
            assertEquals(address, directory.addressAt(i, false))
            assertEquals(address, directory.addressAt(hits.lastIndex - i, true))
        }
        assertEquals(80, SelectionRules.search(groups, "下卷").size)
    }

    @Test fun emptyQueryAndNoMatchesAreSafe() {
        assertTrue(SelectionRules.search(emptyList(), "37").isEmpty())
        assertTrue(SelectionRules.search(listOf(PlayGroup("空卷", emptyList())), "37").isEmpty())
        assertTrue(SelectionRules.search(listOf(PlayGroup("上卷", episodes(3))), "   ").isEmpty())
        assertTrue(SelectionRules.search(listOf(PlayGroup("上卷", episodes(3))), "不存在").isEmpty())
        assertEquals(-1, SelectionDirectory(0, 0).positionOf(SelectionAddress(0, 0), true))
    }

    @Test(expected = IllegalArgumentException::class)
    fun outOfRangeNeverBecomesAPlaybackAddress() {
        SelectionDirectory(0, 0).addressAt(0, false)
    }

    @Test fun accessibilityAndWideScreensKeepBoundedPages() {
        assertEquals(50, SelectionRules.pageSize(320f, 1f, false))
        assertEquals(100, SelectionRules.pageSize(400f, 1f, false))
        assertEquals(200, SelectionRules.pageSize(800f, 1f, false))
        assertEquals(50, SelectionRules.pageSize(800f, 1.5f, false))
        assertEquals(50, SelectionRules.pageSize(800f, 1f, true))
    }

    @Test fun metadataDoesNotChangeLoadedDirectory() {
        assertEquals(1000, SelectionRules.declaredCount("共1000集"))
        assertNull(SelectionRules.declaredCount("连载中"))
        assertEquals(73, SelectionDirectory(0, 73).size)
    }
}
