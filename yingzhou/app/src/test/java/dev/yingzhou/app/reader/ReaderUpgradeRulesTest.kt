package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderUpgradeRulesTest {
    @Test fun nativePanelValuesRoundTrip() {
        val settings = ReaderProgressStore.Settings(
            size = 30f, spacing = 1.0f, theme = 8, paragraphSpacing = 0.5f,
            letterSpacing = 0.07f, fontWeight = 415, indent = 2f, marginDp = 6f,
            pageMode = ReaderPageMode.SIMULATE.name, pageSpeed = ReaderPageSpeed.ELEGANT.name,
            sharedLayout = false, infoVisible = false)
        val decoded = ReaderUpgradeRules.decode(ReaderUpgradeRules.encode(settings), ReaderProgressStore.Settings())
        assertEquals(settings, decoded)
        assertEquals(ReaderPageMode.SIMULATE, decoded.mode)
        assertTrue(decoded.mode.paged)
        assertFalse(ReaderPageMode.SCROLL.paged)
    }

    @Test fun clampKeepsScreenshotRanges() {
        val clamped = ReaderUpgradeRules.clamp(ReaderProgressStore.Settings(
            size = 99f, letterSpacing = 9f, fontWeight = 2000, theme = 99))
        assertEquals(40f, clamped.size)
        assertEquals(0.3f, clamped.letterSpacing)
        assertEquals(900, clamped.fontWeight)
        assertEquals(11, clamped.theme)
    }

    @Test fun themePresetsCoverScreenshotNames() {
        val names = ReaderUpgradeRules.themePresets.map { it.name }
        listOf("暖笺", "月白", "柿染", "雾青", "竹影", "素笺").forEach { assertTrue(it in names) }
        assertTrue(InkReaderRules.night(9))
        assertTrue(InkReaderRules.night(11))
        assertEquals(9, InkReaderRules.toggleTheme(8, 3))
        assertEquals(10, InkReaderRules.toggleTheme(11, 3))
    }

    @Test fun themePresetsCoverAllTwelvePapersExactlyOnce() {
        val presets = ReaderUpgradeRules.themePresets
        assertEquals((0..11).toSet(), presets.flatMap { listOf(it.day, it.night) }.toSet())
        assertEquals(12, presets.flatMap { listOf(it.day, it.night) }.size)
        presets.forEach { preset ->
            assertFalse(InkReaderRules.night(preset.day))
            assertTrue(InkReaderRules.night(preset.night))
            assertEquals(preset.night, InkReaderRules.toggleTheme(preset.day, 3))
            assertEquals(preset.day, InkReaderRules.toggleTheme(preset.night, 3))
        }
    }

    @Test fun clampRaisesTextClarityFloors() {
        val clamped = ReaderUpgradeRules.clamp(ReaderProgressStore.Settings(
            letterSpacing = -0.05f, fontWeight = 100))
        assertEquals(0f, clamped.letterSpacing)
        assertEquals(300, clamped.fontWeight)
    }

    @Test fun chapterTitlePercentDecoded() {
        assertEquals("第1章 大自在天魔经！",
            InkReaderRules.cleanTitle("第1章%20%20大自在天魔经！"))
        assertEquals("第1章" to "大自在天魔经！",
            InkReaderRules.chapter("第1章%20%20大自在天魔经！"))
        assertEquals("C++ 入门", InkReaderRules.cleanTitle("C++ 入门"))
    }

    @Test fun reviewSupportOnlyFromSourceSignals() {
        val fanqie = ReaderUpgradeRules.reviewSupport("[{\"id\":\"段评\"},{\"id\":\"章评\"}]", "<button>书评@onclick:openReview()</button>")
        assertTrue(fanqie.paragraph); assertTrue(fanqie.book); assertTrue(fanqie.chapter)
        val none = ReaderUpgradeRules.reviewSupport("[]", "")
        assertFalse(none.any)
    }

    @Test fun reviewSupportWithDefinitionGatesVideoAndReadsDefinedSignals() {
        // 视频源不套书评：详情信号再明确也整组关闭。
        val video = ReaderUpgradeRules.reviewSupport(
            "[{\"id\":\"段评\"}]", "书评", """{"bookSourceType":4}""")
        assertFalse(video.any)
        // 定义里的 customButton 书评信号生效，详情无信号也可。
        val defined = ReaderUpgradeRules.reviewSupport(
            "[]", "", """{"bookSourceType":0,"customButton":[{"name":"书评"}]}""")
        assertTrue(defined.book)
        assertFalse(defined.paragraph)
        // 坏定义不抛错，退回详情信号（旧行为）。
        val broken = ReaderUpgradeRules.reviewSupport("[{\"id\":\"段评\"}]", "", "{oops")
        assertTrue(broken.paragraph); assertTrue(broken.chapter)
    }

    @Test fun pageSpeedsOrdered() {
        val speeds = ReaderPageSpeed.entries.map { it.millis }
        assertEquals(speeds.sorted(), speeds)
        assertEquals(listOf("覆盖", "微读", "左右滑动", "仿真", "上下滚动", "无动画"),
            ReaderPageMode.entries.map { it.label })
    }

    @Test fun chapterRefreshOnlyForOwnSourceAfterPanelCloses() {
        assertTrue(ReaderUpgradeRules.shouldRefreshChapter(1, 2, "fq", "fq", false, true))
        // Panel still open: wait, do not tear it down.
        assertFalse(ReaderUpgradeRules.shouldRefreshChapter(1, 2, "fq", "fq", true, true))
        // Other source / already handled / nothing loaded yet.
        assertFalse(ReaderUpgradeRules.shouldRefreshChapter(1, 2, "other", "fq", false, true))
        assertFalse(ReaderUpgradeRules.shouldRefreshChapter(2, 2, "fq", "fq", false, true))
        assertFalse(ReaderUpgradeRules.shouldRefreshChapter(1, 2, "fq", "fq", false, false))
    }

    @Test fun directionToggleRoundTripsAndRestoresLastPagedVariant() {
        assertEquals(ReaderPageMode.SCROLL,
            ReaderUpgradeRules.toggledMode(ReaderPageMode.COVER, ReaderPageMode.COVER))
        assertEquals(ReaderPageMode.COVER,
            ReaderUpgradeRules.toggledMode(ReaderPageMode.SCROLL, ReaderPageMode.COVER))
        assertEquals(ReaderPageMode.SLIDE,
            ReaderUpgradeRules.toggledMode(ReaderPageMode.SCROLL, ReaderPageMode.SCROLL))
    }
}
