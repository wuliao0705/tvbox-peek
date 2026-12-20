package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.PerShowTrackMemory
import dev.yingzhou.app.player.advanced.SavedTrackChoice
import dev.yingzhou.app.player.advanced.TrackDescriptor
import dev.yingzhou.app.player.advanced.TrackMemoryMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** per-show 音轨/字幕记忆 + 章节感知跳过（Stremio/Plex/Jellyfin 口径）。 */
class PerShowTrackAndChapterSkipTest {

    private fun candidate(language: String, label: String = "", channels: Int = 0,
        supported: Boolean = true) = PerShowTrackMemory.Candidate(
        TrackDescriptor(language = language, label = label, channelCount = channels), supported)

    @Test fun trackMemoryMatchesSameLanguageNextEpisode() {
        val saved = TrackDescriptor(language = "ja", label = "Japanese", channelCount = 2)
        val nextEpisode = listOf(candidate("en", "English", 6), candidate("ja", "Japanese", 2))
        assertEquals(1, PerShowTrackMemory.match(saved, nextEpisode))
        // 语言子标签差异（zh-Hans vs zh）仍算同语言
        assertEquals(0, PerShowTrackMemory.match(
            TrackDescriptor(language = "zh-Hans"),
            listOf(candidate("zh"), candidate("en"))))
    }

    @Test fun trackMemoryFallsBackWhenTrackGone() {
        // 失效轨：同语言一条都没有 -> null，上层回退自动，不错选其他语言
        assertNull(PerShowTrackMemory.match(
            TrackDescriptor(language = "ko"),
            listOf(candidate("ja"), candidate("en"))))
        // 唯一同语言但设备不支持 -> null
        assertNull(PerShowTrackMemory.match(
            TrackDescriptor(language = "ja"),
            listOf(candidate("ja", supported = false), candidate("en"))))
        // 无语言无标签的描述符无从匹配
        assertNull(PerShowTrackMemory.match(
            TrackDescriptor(id = "2"), listOf(candidate("", ""), candidate("", ""))))
        assertNull(PerShowTrackMemory.match(TrackDescriptor(language = "ja"), emptyList()))
    }

    @Test fun trackMemoryDisambiguatesSameLanguageByLabelAndChannels() {
        val saved = TrackDescriptor(language = "zh", label = "国语", channelCount = 6)
        val candidates = listOf(
            candidate("zh", "粤语", 2), candidate("zh", "国语", 2), candidate("zh", "国语", 6))
        assertEquals(2, PerShowTrackMemory.match(saved, candidates))
        // 语言未知时靠标签匹配
        assertEquals(1, PerShowTrackMemory.match(
            TrackDescriptor(label = "简体中文"),
            listOf(candidate("", "繁体中文"), candidate("", "简体中文"))))
    }

    @Test fun trackMemoryEncodeDecodeRoundTripAndGarbage() {
        val pinned = SavedTrackChoice(TrackMemoryMode.PINNED,
            TrackDescriptor(language = "JA", label = "日语|主音轨", id = "a1",
                mimeType = "audio/mp4a-latm", codecs = "mp4a.40.2", channelCount = 2))
        val decoded = PerShowTrackMemory.decode(PerShowTrackMemory.encode(pinned))!!
        assertEquals(TrackMemoryMode.PINNED, decoded.mode)
        assertEquals("ja", decoded.descriptor!!.language)
        assertEquals(2, decoded.descriptor.channelCount)
        assertEquals(TrackMemoryMode.AUTO,
            PerShowTrackMemory.decode(PerShowTrackMemory.encode(
                SavedTrackChoice(TrackMemoryMode.AUTO)))!!.mode)
        assertEquals(TrackMemoryMode.OFF,
            PerShowTrackMemory.decode(PerShowTrackMemory.encode(
                SavedTrackChoice(TrackMemoryMode.OFF)))!!.mode)
        assertNull(PerShowTrackMemory.decode(null))
        assertNull(PerShowTrackMemory.decode("garbage"))
        assertNull(PerShowTrackMemory.decode("pin|||||||0|0"))
    }

    @Test fun chapterClassifyKeywords() {
        assertEquals(SegmentPlaybackPolicy.Category.INTRO, ChapterSkipRules.classify("Intro"))
        assertEquals(SegmentPlaybackPolicy.Category.INTRO, ChapterSkipRules.classify("Opening Credits"))
        assertEquals(SegmentPlaybackPolicy.Category.INTRO, ChapterSkipRules.classify("片头"))
        assertEquals(SegmentPlaybackPolicy.Category.RECAP, ChapterSkipRules.classify("Previously On"))
        assertEquals(SegmentPlaybackPolicy.Category.RECAP, ChapterSkipRules.classify("前情提要"))
        assertEquals(SegmentPlaybackPolicy.Category.OUTRO, ChapterSkipRules.classify("End Credits"))
        assertEquals(SegmentPlaybackPolicy.Category.OUTRO, ChapterSkipRules.classify("片尾"))
        assertEquals(SegmentPlaybackPolicy.Category.PREVIEW, ChapterSkipRules.classify("下集预告"))
        assertNull(ChapterSkipRules.classify("Chapter 3"))
        assertNull(ChapterSkipRules.classify("Introduction to the Town"))
        assertNull(ChapterSkipRules.classify(""))
    }

    @Test fun chapterMarksDeriveEndsAndGatePositions() {
        val duration = 24 * 60_000L
        val marks = ChapterSkipRules.marks(listOf(
            MediaChapter("Recap", 0),
            MediaChapter("Intro", 30_000),
            MediaChapter("Part A", 120_000),
            MediaChapter("Credits", duration - 90_000),
        ), duration)
        assertEquals(3, marks.size)
        assertEquals(SegmentPlaybackPolicy.Category.RECAP, marks[0].category)
        assertEquals(30_000L, marks[0].endMs)
        assertEquals(120_000L, marks[1].endMs)
        assertEquals(duration, marks[2].endMs)
        // 判定复用 SegmentPlaybackPolicy：段内自动跳到段尾，段外不跳
        val action = SegmentPlaybackPolicy.decide(marks, 60_000)
        assertEquals(120_000L, (action as SegmentPlaybackPolicy.Action.Seek).toMs)
        assertEquals(SegmentPlaybackPolicy.Action.None,
            SegmentPlaybackPolicy.decide(marks, 300_000))
        // 位置不合理：片尾章节出现在开头 / 片头章节出现在结尾，一律不跳
        assertTrue(ChapterSkipRules.marks(listOf(
            MediaChapter("Credits", 0, 60_000),
            MediaChapter("Intro", duration - 60_000, duration),
        ), duration).isEmpty())
        // 过短/过长段丢弃；终点推导不出（无下一章、无时长）丢弃
        assertTrue(ChapterSkipRules.marks(
            listOf(MediaChapter("Intro", 0, 1_000)), duration).isEmpty())
        assertTrue(ChapterSkipRules.marks(
            listOf(MediaChapter("Intro", 0)), 0L).isEmpty())
    }

    @Test fun chapterMarksYieldToManualConfig() {
        val duration = 24 * 60_000L
        val manual = SeriesSkipConfig("s",
            intro = SkipSegment(SkipKind.INTRO, 0, 45_000))
        val combined = ChapterSkipRules.combinedMarks(manual, listOf(
            MediaChapter("Intro", 0, 90_000),
            MediaChapter("Credits", duration - 60_000, duration),
        ), duration)
        // 同类重叠手动优先：片头停在手动的 45 秒，不被章节段延长到 90 秒
        val intro = combined.first { it.category == SegmentPlaybackPolicy.Category.INTRO }
        assertEquals(45_000L, intro.endMs)
        assertTrue(combined.any { it.category == SegmentPlaybackPolicy.Category.OUTRO })
    }
}
