package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackDisplayOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DramaFeedTest {
    private fun card(id: String) = Vod(vodId = id, vodName = id)

    @Test fun appendKeepsOldPrefixAndDeduplicatesCumulativePage() {
        val old = DramaList(cards = listOf(card("a"), card("b")), page = 1, more = true)
        val result = appendDramaFeed(old, DramaFeedBatch(listOf(card("b"), card("c"), card("d")), 2, true)) { it.reversed() }
        assertEquals(listOf("a", "b"), result.cards.take(2).map { it.vodId })
        assertEquals(listOf("a", "b", "d", "c"), result.cards.map { it.vodId })
        assertEquals(2, result.page)
        assertTrue(result.more)
    }

    @Test fun appendNeverDuplicatesIdsAcrossRepeatedPages() {
        var state = DramaList()
        state = appendDramaFeed(state, DramaFeedBatch(listOf(card("a"), card("b")), 1, true)) { it }
        state = appendDramaFeed(state, DramaFeedBatch(listOf(card("a"), card("b"), card("c")), 2, false)) { it }
        state = appendDramaFeed(state, DramaFeedBatch(listOf(card("c"), card("d")), 3, false)) { it }
        assertEquals(listOf("a", "b", "c", "d"), state.cards.map { it.vodId })
    }

    @Test fun failedInitialRequestCanRetryWithoutLosingQueue() { runBlocking {
        var calls = 0
        val source = object : DramaFeedSource {
            override suspend fun initial(): DramaFeedBatch {
                calls++
                if (calls == 1) error("temporary")
                return DramaFeedBatch(listOf(card("a"), card("b")), 1, false)
            }
            override suspend fun next() = error("not expected") as DramaFeedBatch
            override suspend fun close() = Unit
        }
        val scope = CoroutineScope(Dispatchers.Unconfined)
        var published = DramaList()
        val queue = DramaFeedQueue(scope, source, { published = it }) { it }
        queue.retry()
        assertTrue(published.error.isNotBlank())
        queue.retry()
        assertEquals(listOf("a", "b"), published.cards.map { it.vodId })
        assertEquals(2, calls)
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    } }

    @Test fun dramaLayoutHonorsFullUserRangeInsideSafeInset() {
        for (font in (0..13).map { 10f + 2f * it }) {
            val result = dramaDanmakuLayout(412f, 860f,
                PlaybackDisplayOptions(danmakuTextSp = font, danmakuArea = .15f))
            assertEquals(font, result.display.danmakuTextSp, .001f)
            assertEquals(.15f, result.display.danmakuArea, .001f)
            assertEquals(62f, result.topInsetDp, .001f)
        }
        val wide = dramaDanmakuLayout(860f, 412f,
            PlaybackDisplayOptions(danmakuTextSp = 36f, danmakuArea = 1f, danmakuDensity = 80))
        assertEquals(36f, wide.display.danmakuTextSp, .001f)
        assertEquals(1f, wide.display.danmakuArea, .001f)
        assertEquals(80, wide.display.danmakuDensity)
    }

    @Test fun normalAndDramaPreferenceNamesAreDistinctByContract() {
        assertEquals("drama-display-v1", DRAMA_DISPLAY_PREFS)
        assertNotEquals("playback-display-v1", DRAMA_DISPLAY_PREFS)
    }
}
