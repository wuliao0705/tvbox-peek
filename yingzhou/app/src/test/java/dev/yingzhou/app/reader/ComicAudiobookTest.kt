package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicAudiobookTest {

    @Test fun comicModes() {
        assertEquals(
            listOf(2, 3), ComicRules.visiblePages(ComicMode.DOUBLE_PAGE, 3, 10),
        )
        assertEquals(4, ComicRules.step(ComicMode.DOUBLE_PAGE, 2, 10, true))
        assertEquals(9, ComicRules.step(ComicMode.PAGED, 9, 10, true))
        val preload = ComicRules.preloadPages(ComicPrefs(preloadAhead = 3), 5, 20)
        assertEquals(listOf(4, 6, 7, 8), preload.sorted())
        assertEquals(50, ComicRules.restorePage(25, 50, 100))
        // 只剔时效/签名参数去重；?page= 这类区分页码的参数必须保留，
        // 整段去掉 query 会把整章不同页误删成一页。
        assertEquals(
            listOf("https://a/1.jpg?token=aaa", "https://a/2.jpg"),
            ComicRules.dedupeImages(
                listOf("https://a/1.jpg?token=aaa", "https://a/1.jpg?token=bbb", "https://a/2.jpg"),
            ),
        )
        assertEquals(
            listOf("https://a/p.jpg?page=1", "https://a/p.jpg?page=2"),
            ComicRules.dedupeImages(
                listOf("https://a/p.jpg?page=1", "https://a/p.jpg?page=2"),
            ),
        )
        assertTrue(ComicRules.nearEnd(18, 20))
        assertFalse(ComicRules.nearEnd(10, 20))
    }

    @Test fun audiobookQueueAndSleep() {
        val q = AudiobookQueue("book1", chapterIndex = 2, chapterCount = 3,
            state = AudiobookState.PLAYING)
        val next = AudiobookRules.onChapterFinished(q)
        assertEquals(AudiobookState.FINISHED, next.state)
        val mid = AudiobookRules.onChapterFinished(q.copy(chapterIndex = 1))
        assertEquals(2, mid.chapterIndex)
        assertEquals(0, mid.charOffset)
        val timed = AudiobookRules.setSleepTimer(q, 30, 1_000_000L)
        assertFalse(AudiobookRules.sleepExpired(timed, 1_000_000L))
        assertTrue(AudiobookRules.sleepExpired(timed, 1_000_000L + 31 * 60_000L))
        assertEquals(30, AudiobookRules.sleepRemainingMin(timed, 1_000_000L))
        assertTrue(AudiobookRules.shouldPrefetchNext(850, 1000))
        assertEquals(0, AudiobookRules.restoreOffset(1500, 1000))
        assertEquals(500, AudiobookRules.restoreOffset(500, 1000))
    }
}
