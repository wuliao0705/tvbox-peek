package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 专注标尺（Moon+ Reading Ruler 式）纯规则 + 舒适设置归一。 */
class ReadingRulerRulesTest {

    @Test fun defaultsOffAndCentered() {
        val comfort = ReaderComfortSettings()
        assertFalse(comfort.rulerEnabled)
        assertEquals(ReadingRulerRules.DEFAULT_POSITION, comfort.rulerPosition, 0.001f)
        assertEquals(ReadingRulerRules.DEFAULT_HEIGHT_DP, comfort.rulerHeightDp)
    }

    @Test fun clampPositionAndHeight() {
        assertEquals(ReadingRulerRules.MIN_POSITION,
            ReadingRulerRules.clampPosition(-1f), 0.001f)
        assertEquals(ReadingRulerRules.MAX_POSITION,
            ReadingRulerRules.clampPosition(2f), 0.001f)
        assertEquals(0.5f, ReadingRulerRules.clampPosition(0.5f), 0.001f)
        assertEquals(ReadingRulerRules.DEFAULT_POSITION,
            ReadingRulerRules.clampPosition(Float.NaN), 0.001f)
        assertEquals(ReadingRulerRules.MIN_HEIGHT_DP, ReadingRulerRules.clampHeightDp(1))
        assertEquals(ReadingRulerRules.MAX_HEIGHT_DP, ReadingRulerRules.clampHeightDp(999))
    }

    @Test fun dragMovesByViewportFraction() {
        // 视口 1000px 下拖 100px = 位置 +0.1；上拖减小；钳在合法区间。
        assertEquals(0.6f, ReadingRulerRules.draggedPosition(0.5f, 100f, 1000f), 0.001f)
        assertEquals(0.4f, ReadingRulerRules.draggedPosition(0.5f, -100f, 1000f), 0.001f)
        assertEquals(ReadingRulerRules.MAX_POSITION,
            ReadingRulerRules.draggedPosition(0.9f, 500f, 1000f), 0.001f)
        assertEquals(ReadingRulerRules.MIN_POSITION,
            ReadingRulerRules.draggedPosition(0.1f, -500f, 1000f), 0.001f)
    }

    @Test fun dragWithUnknownViewportStaysPut() {
        assertEquals(0.5f, ReadingRulerRules.draggedPosition(0.5f, 100f, 0f), 0.001f)
        assertEquals(0.5f, ReadingRulerRules.draggedPosition(0.5f, Float.NaN, 1000f), 0.001f)
    }

    @Test fun bandTopCentersAndClampsInsideViewport() {
        assertEquals(450f, ReadingRulerRules.bandTopPx(0.5f, 100f, 1000f), 0.001f)
        assertEquals(0f, ReadingRulerRules.bandTopPx(0.05f, 200f, 1000f), 0.001f)
        assertEquals(800f, ReadingRulerRules.bandTopPx(0.95f, 200f, 1000f), 0.001f)
        assertEquals(0f, ReadingRulerRules.bandTopPx(0.5f, 100f, 0f), 0.001f)
    }

    @Test fun onlyShowsOnTextWhenEnabled() {
        assertTrue(ReadingRulerRules.shouldShow(enabled = true, isTextChapter = true))
        assertFalse(ReadingRulerRules.shouldShow(enabled = true, isTextChapter = false))
        assertFalse(ReadingRulerRules.shouldShow(enabled = false, isTextChapter = true))
    }

    @Test fun comfortNormalizedClampsRulerFields() {
        val clean = ReaderComfortSettings(
            rulerEnabled = true, rulerPosition = 9f, rulerHeightDp = 1).normalized()
        assertTrue(clean.rulerEnabled)
        assertEquals(ReadingRulerRules.MAX_POSITION, clean.rulerPosition, 0.001f)
        assertEquals(ReadingRulerRules.MIN_HEIGHT_DP, clean.rulerHeightDp)
    }
}
