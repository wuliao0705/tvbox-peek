package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.PlaybackTrackSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** OneFilm 0.1.60 经验：音轨/字幕语言码显示中文名，chi 不再原样露码。 */
class TrackLanguageNameTest {
    @Test fun iso6392CodesBecomeChineseNames() {
        assertEquals("中文", PlaybackTrackSelection.languageDisplayName("chi"))
        assertEquals("中文", PlaybackTrackSelection.languageDisplayName("zho"))
        assertEquals("英语", PlaybackTrackSelection.languageDisplayName("eng"))
        assertEquals("日语", PlaybackTrackSelection.languageDisplayName("jpn"))
        assertEquals("粤语", PlaybackTrackSelection.languageDisplayName("yue"))
    }

    @Test fun bcp47AndCaseAndRegionHandled() {
        assertEquals("中文", PlaybackTrackSelection.languageDisplayName("zh-CN"))
        assertEquals("英语", PlaybackTrackSelection.languageDisplayName("EN"))
        assertEquals("中文", PlaybackTrackSelection.languageDisplayName("chi-Hans"))
    }

    @Test fun unknownAndBlankReturnNull() {
        assertNull(PlaybackTrackSelection.languageDisplayName(null))
        assertNull(PlaybackTrackSelection.languageDisplayName(""))
        assertNull(PlaybackTrackSelection.languageDisplayName("und"))
    }

    @Test fun unmappedCodeFallsBackToCodeNotBlank() {
        val name = PlaybackTrackSelection.languageDisplayName("xyz")
        assertEquals("xyz", name)
    }
}
