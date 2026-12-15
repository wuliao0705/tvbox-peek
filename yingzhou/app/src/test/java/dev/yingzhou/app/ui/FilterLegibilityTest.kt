package dev.yingzhou.app.ui

import dev.yingzhou.app.ui.home.visibleFilterIndices
import dev.yingzhou.app.ui.appearance.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class FilterLegibilityTest {
    @Test fun selectedOptionStaysVisibleWithoutGrowingPastRow() {
        val random = Random(91)
        repeat(4000) {
            val widths = List(random.nextInt(1, 40)) { random.nextInt(24, 240) }
            val available = random.nextInt(30, 420)
            val selected = random.nextInt(-1, widths.size)
            val fit = visibleFilterIndices(widths, available, selected, 3)
            assertTrue(fit.isNotEmpty())
            assertEquals(fit.distinct().sorted(), fit)
            if (selected >= 0) assertTrue("Selected option disappeared", selected in fit)
            if (fit.all { widths[it] <= available })
                assertTrue("Row overflow", fit.sumOf { widths[it] } + 3 * (fit.size - 1) <= available)
            else assertEquals("Overlong label must have the row to itself", 1, fit.size)
        }
    }
    @Test fun narrowRowsStillHaveSelectedAndFullMenuRemainsSeparate() {
        assertEquals(listOf(4), visibleFilterIndices(listOf(42, 44, 120, 140, 260), 190, 4, 3))
        assertEquals(emptyList<Int>(), visibleFilterIndices(listOf(60), 0, 0, 3))
        assertEquals(emptyList<Int>(), visibleFilterIndices(emptyList(), 280, -1, 3))
        assertEquals(listOf(0, 1, 2, 3, 4), visibleFilterIndices(List(5) { 42 }, 240, 2, 3))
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
