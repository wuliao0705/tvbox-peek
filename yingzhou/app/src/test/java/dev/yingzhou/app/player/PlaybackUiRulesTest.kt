package dev.yingzhou.app.player

import dev.yingzhou.app.ui.home.CarouselWindow
import org.junit.Assert.*
import org.junit.Test

class PlaybackUiRulesTest {
    @Test fun carouselHasBothNeighborsAtInitialAndLogicalEnd() {
        for (count in listOf(2, 3, 10, 100, 101, 150)) {
            val first = CarouselWindow.initial(count)
            assertTrue(first > 0)
            assertTrue(first + count < CarouselWindow.pages(count))
            assertEquals(0, CarouselWindow.index(first, count))
            assertEquals(count - 1, CarouselWindow.index(first - 1, count))
            assertEquals(1, CarouselWindow.index(first + 1, count))
            val end = first + count - 1
            assertEquals(0, CarouselWindow.index(end + 1, count))
        }
    }
    @Test fun onePosterNeedsNoArtificialPreviousItem() {
        assertEquals(1, CarouselWindow.pages(1))
        assertEquals(0, CarouselWindow.initial(1))
        assertEquals(0, CarouselWindow.index(0, 1))
    }
    @Test fun playbackSpeedInputIncludesBoundsAndRejectsNonFinite() {
        assertEquals(.25f, PlaybackSpeedRules.parse("0.25")!!, 0f)
        assertEquals(8f, PlaybackSpeedRules.parse("8")!!, 0f)
        assertEquals(1.37f, PlaybackSpeedRules.parse("1.37")!!, 0f)
        for (bad in listOf("0.24", "8.01", "0", "-2", "NaN", "Infinity", "", "x"))
            assertNull(bad, PlaybackSpeedRules.parse(bad))
    }
    @Test fun holdReleaseAndRepeatedCleanupRestoreExactOriginalSpeed() {
        var speed = 1.37f
        val calls = mutableListOf<Float>()
        val hold = HoldSpeedSession({ speed }, { speed = it; calls += it })
        assertEquals(1.37f, hold.begin(8f), 0f)
        assertTrue(hold.active)
        assertEquals(8f, speed, 0f)
        hold.begin(4f)
        assertEquals(8f, speed, 0f)
        hold.end(); hold.end()
        assertFalse(hold.active)
        assertEquals(1.37f, speed, 0f)
        assertEquals(listOf(8f, 1.37f), calls)
    }
    @Test fun gestureCancellationAndRendererDisposalUseSameCleanup() {
        var speed = .25f
        val hold = HoldSpeedSession({ speed }, { speed = it })
        try { hold.begin(3.25f); throw java.util.concurrent.CancellationException() }
        catch (_: java.util.concurrent.CancellationException) { hold.end() }
        assertEquals(.25f, speed, 0f)
        hold.begin(2f); hold.end()
        assertEquals(.25f, speed, 0f)
    }
    @Test fun invalidHoldSpeedLeavesPlayerUntouched() {
        var speed = 1f
        val hold = HoldSpeedSession({ speed }, { speed = it })
        for (bad in listOf(0f, 8.1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            try { hold.begin(bad); fail("invalid hold accepted") } catch (_: IllegalArgumentException) {}
            assertEquals(1f, speed, 0f); assertFalse(hold.active)
        }
    }
}
