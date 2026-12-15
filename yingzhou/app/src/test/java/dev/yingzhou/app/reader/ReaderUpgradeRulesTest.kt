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
        listOf("好看的", "无聊优选", "番茄小说", "新的", "竹").forEach { assertTrue(it in names) }
        assertTrue(InkReaderRules.night(9))
        assertTrue(InkReaderRules.night(11))
        assertEquals(9, InkReaderRules.toggleTheme(8, 3))
        assertEquals(10, InkReaderRules.toggleTheme(11, 3))
    }

    @Test fun reviewSupportOnlyFromSourceSignals() {
        val fanqie = ReaderUpgradeRules.reviewSupport("[{\"id\":\"段评\"},{\"id\":\"章评\"}]", "书评")
        assertTrue(fanqie.paragraph); assertTrue(fanqie.book); assertTrue(fanqie.chapter)
        val none = ReaderUpgradeRules.reviewSupport("[]", "")
        assertFalse(none.any)
    }

    @Test fun pageSpeedsOrdered() {
        val speeds = ReaderPageSpeed.entries.map { it.millis }
        assertEquals(speeds.sorted(), speeds)
        assertEquals(listOf("覆盖", "微读", "滑动", "仿真", "滚动", "无动画"),
            ReaderPageMode.entries.map { it.label })
    }
}
