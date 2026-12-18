package dev.yingzhou.app.ui

import dev.yingzhou.app.ui.home.filterItemNeedsScroll
import dev.yingzhou.app.ui.home.filterRowInitialIndex
import dev.yingzhou.app.ui.home.filterRowScrollOffsetPx
import dev.yingzhou.app.ui.appearance.*
import org.junit.Assert.*
import org.junit.Test

class FilterLegibilityTest {
    // 二级分类行内横滑（优化清单01）：旧 visibleFilterIndices 静态塞行已删，
    // 改测横滑行的起始位置与选中项滚入判定。
    @Test fun filterRowStartsOneBeforeSelection() {
        assertEquals(0, filterRowInitialIndex(-1, 20))
        assertEquals(0, filterRowInitialIndex(0, 20))
        assertEquals(0, filterRowInitialIndex(1, 20))
        assertEquals(4, filterRowInitialIndex(5, 20))
        assertEquals(19, filterRowInitialIndex(25, 20))
        assertEquals(0, filterRowInitialIndex(5, 0))
    }
    @Test fun filterItemScrollsOnlyWhenNotVisible() {
        // Fully inside the viewport: leave the row where the user put it.
        assertFalse(filterItemNeedsScroll(10, 60, 0, 300))
        assertFalse(filterItemNeedsScroll(240, 60, 0, 300))
        // Clipped at either edge or wholly outside: scroll it in.
        assertTrue(filterItemNeedsScroll(-20, 60, 0, 300))
        assertTrue(filterItemNeedsScroll(270, 60, 0, 300))
        assertTrue(filterItemNeedsScroll(400, 60, 0, 300))
        // Over-wide chip already covering the viewport: scrolling reveals no more.
        assertFalse(filterItemNeedsScroll(-50, 400, 0, 300))
        // Degenerate geometry: ask for a scroll rather than trusting it.
        assertTrue(filterItemNeedsScroll(0, 0, 0, 300))
        assertTrue(filterItemNeedsScroll(0, 60, 300, 300))
    }
    @Test fun filterRowContextOffsetOnlyWhenChipStillFits() {
        // Chip + context slice fit: keep the previous chip peeking in.
        assertEquals(-56, filterRowScrollOffsetPx(120, 300, 56))
        assertEquals(-56, filterRowScrollOffsetPx(244, 300, 56))
        // Wide chip: align to start instead of clipping it further.
        assertEquals(0, filterRowScrollOffsetPx(245, 300, 56))
        assertEquals(0, filterRowScrollOffsetPx(400, 300, 56))
        assertEquals(0, filterRowScrollOffsetPx(120, 300, 0))
    }
    @Test fun textCorrectionKeepsGoodInkAndRaisesPoorContrast() {
        assertEquals(0xff172033L, legibleInk(0xff172033, 0xfff7f8fa))
        for (surface in listOf(0xff1c2026L, 0xfff7f8faL, 0xff808080L, 0xff172a26L)) {
            for (ink in listOf(surface, 0xffb0b0b0L, 0xffabcdefL, 0xff558866L)) {
                val result = legibleInk(ink, surface)
                val attainable = maxOf(inkContrast(0xff000000, surface), inkContrast(0xffffffff, surface))
                assertTrue(inkContrast(result, surface) + 1e-6 >= minOf(7.0, attainable))
            }
        }
    }
    @Test fun blendPreservesOpaqueEndpointColors() {
        assertEquals(0xff112233L, blendInk(0xff112233, 0xffeeddcc, 0f))
        assertEquals(0xffeeddccL, blendInk(0xff112233, 0xffeeddcc, 1f))
        assertEquals(0xff112233L, blendInk(0xff112233, 0xffeeddcc, -3f))
    }
}
