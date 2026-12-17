package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** C组听歌：取链失败人话 + 歌词偏移设置（纯逻辑）。 */
class MusicMultilineCTest {

    @Test fun blockIpBecomesHuman() {
        val msg = MusicErrorHumanizer.humanize("block ip")
        assertTrue(msg.contains("换一条音源"))
        assertTrue(!msg.contains("block"))
    }

    @Test fun timeoutAnd403Human() {
        assertTrue(MusicErrorHumanizer.humanize("Read timed out")
            .contains("超时"))
        assertTrue(MusicErrorHumanizer.humanize("HTTP 403")
            .contains("403"))
        assertTrue(MusicErrorHumanizer.humanize("ERROR_CODE_IO_BAD_HTTP_STATUS")
            .contains("换一首"))
    }

    @Test fun emptyAndSummary() {
        assertTrue(MusicErrorHumanizer.humanize(null).contains("换一首"))
        val s = MusicErrorHumanizer.summarize(listOf(
            "源A(320k)：block ip", "源B(128k)：block ip"))
        assertTrue(s.contains("已试 2 次"))
    }

    @Test fun lyricOffsetClamped() {
        assertEquals(5000L, LyricSettings(offsetMs = 99999).clamped().offsetMs)
        assertEquals(-5000L, LyricSettings(offsetMs = -99999).clamped().offsetMs)
        assertEquals(500L, LyricSettings(offsetMs = 500).clamped().offsetMs)
    }
}
