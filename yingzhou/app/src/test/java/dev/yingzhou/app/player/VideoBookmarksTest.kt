package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.VideoBookmark
import dev.yingzhou.app.player.advanced.VideoBookmarks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoBookmarksTest {
    @Test fun addSortsAndDedupesNearSameEpisode() {
        var list = VideoBookmarks.add(emptyList(), VideoBookmark(1, "第2集", 60_000, 1))
        list = VideoBookmarks.add(list, VideoBookmark(0, "第1集", 30_000, 2))
        list = VideoBookmarks.add(list, VideoBookmark(1, "第2集", 61_000, 3))
        assertEquals(2, list.size)
        assertEquals(0, list[0].episodeIndex)
        assertEquals(61_000L, list[1].positionMs)
    }

    @Test fun encodeDecodeRoundTripAndCorruptSkipped() {
        val list = listOf(VideoBookmark(0, "第1集", 12_345, 99), VideoBookmark(2, "", 3_723_000, 100))
        assertEquals(list, VideoBookmarks.decode(VideoBookmarks.encode(list)))
        assertEquals(1, VideoBookmarks.decode("bad;0|1000|1|第1集;x|y|z").size)
        assertTrue(VideoBookmarks.decode(null).isEmpty())
    }

    @Test fun removeAndTimeLabel() {
        val a = VideoBookmark(0, "第1集", 65_000, 1)
        assertTrue(VideoBookmarks.remove(listOf(a), a).isEmpty())
        assertEquals("01:05", VideoBookmarks.timeLabel(65_000))
        assertEquals("1:02:03", VideoBookmarks.timeLabel(3_723_000))
    }
}
