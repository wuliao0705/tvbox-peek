package dev.yingzhou.app.ui.medialist

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaListLayoutTest {
    @Test fun preferenceValuesRoundTripToExplicitColumnCount() {
        assertEquals(MediaListLayout.ONE, MediaListLayout.fromPreference("list"))
        assertEquals(MediaListLayout.TWO, MediaListLayout.fromPreference("cards_2"))
        assertEquals(MediaListLayout.THREE, MediaListLayout.fromPreference("cards_3"))
        assertEquals(listOf(1, 2, 3), MediaListLayout.entries.map { it.columns })
    }

    @Test fun previousSearchLayoutsAndUnknownValuesRemainCompatible() {
        assertEquals(MediaListLayout.ONE, MediaListLayout.fromPreference("list"))
        assertEquals(MediaListLayout.TWO, MediaListLayout.fromPreference("cards_2"))
        assertEquals(MediaListLayout.THREE, MediaListLayout.fromPreference("cards_3"))
        assertEquals(MediaListLayout.ONE, MediaListLayout.fromPreference("1"))
        assertEquals(MediaListLayout.THREE, MediaListLayout.fromPreference("3"))
        assertEquals(MediaListLayout.ONE, MediaListLayout.fromPreference("invalid", MediaListLayout.ONE))
        assertEquals(MediaListLayout.TWO, MediaListLayout.fromPreference(null))
    }
}
