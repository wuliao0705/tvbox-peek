package dev.yingzhou.app.reader

import org.junit.Assert.*
import org.junit.Test

class SpeechUtterancesTest {
    @Test fun delayedDoneFromPausedChapterIsDiscarded() {
        val gate = SpeechUtterances()
        val old = gate.issue(0, 40)
        gate.invalidate()
        val next = gate.issue(50, 80)
        assertNull(gate.complete(old.id))
        assertEquals(next, gate.match(next.id))
        assertEquals(next, gate.complete(next.id))
        assertNull(gate.complete(next.id))
    }
    @Test fun sameOffsetsStillHaveUniqueTickets() {
        val gate = SpeechUtterances()
        val first = gate.issue(0, 12)
        gate.invalidate()
        val second = gate.issue(0, 12)
        assertNotEquals(first.id, second.id)
        assertNull(gate.match(first.id))
        assertEquals(second, gate.match(second.id))
    }
    @Test fun queuedRangeCannotRewindNewSession() {
        val gate = SpeechUtterances()
        val old = gate.issue(0, 10)
        gate.invalidate()
        val current = gate.issue(40, 70)
        assertNull(gate.range(old.id, 5))
        assertEquals(40, gate.range(current.id, -4))
        assertEquals(55, gate.range(current.id, 15))
        assertEquals(70, gate.range(current.id, 999))
        gate.invalidate()
        assertNull(gate.range(current.id, 1))
    }
    @Test fun chunksUseSafeUtf16Offsets() {
        val text = "甲".repeat(1399) + "😀" + "乙".repeat(50)
        val first = SpeechSegments.next(text, 0)!!
        assertFalse(Character.isHighSurrogate(text[first.end - 1]) && Character.isLowSurrogate(text[first.end]))
        val second = SpeechSegments.next(text, first.end)!!
        assertEquals(first.end, second.start)
        val resumed = SpeechSegments.next("X😀Y", 2)!!
        assertEquals(1, resumed.start)
        assertEquals("😀Y", resumed.text)
    }
    @Test fun punctuationWhitespaceAndBounds() {
        assertNull(SpeechSegments.next(" \n", 0))
        assertNull(SpeechSegments.next("abc", 50))
        assertEquals("abc", SpeechSegments.next("abc", -5)?.text)
        val text = "甲".repeat(500) + "。" + "乙".repeat(500)
        assertEquals("。", SpeechSegments.next(text, 0, 600)?.text?.takeLast(1))
    }
}
