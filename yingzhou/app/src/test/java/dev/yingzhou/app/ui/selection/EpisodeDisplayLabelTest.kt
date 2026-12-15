package dev.yingzhou.app.ui.selection

import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeDisplayLabelTest {
    @Test fun numericEpisodeIsCompact() {
        assertEquals("37", episodeDisplayLabel("第37集", "集"))
        assertEquals("37", episodeDisplayLabel("  第 37 集  ", "集"))
        assertEquals("1000", episodeDisplayLabel("1000集", "集"))
    }

    @Test fun neverRenumbersOrDropsLeadingZeros() {
        assertEquals("0037", episodeDisplayLabel("第0037集", "集"))
        assertEquals("0", episodeDisplayLabel("第0集", "集"))
        assertEquals("99999999999999999999999", episodeDisplayLabel("第99999999999999999999999集", "集"))
    }

    @Test fun keepsDescriptiveAndMixedTitles() {
        listOf("第37集 风起云涌", "第37集（上）", "第37集·重逢", "特别篇", "第37话", "第37-38集", "第三十七集").forEach {
            assertEquals(it, episodeDisplayLabel(it, "集"))
        }
    }

    @Test fun emptyAndPlainNumericNamesRemainSafe() {
        assertEquals("", episodeDisplayLabel("   ", "集"))
        assertEquals("37", episodeDisplayLabel("37", "集"))
        assertEquals("第37集", episodeDisplayLabel("第37集", ""))
    }

    @Test fun differentUnitsAreExplicitAndEscaped() {
        assertEquals("37", episodeDisplayLabel("第37章", "章"))
        assertEquals("37", episodeDisplayLabel("第37话", "话"))
        assertEquals("37", episodeDisplayLabel("第37(卷)", "(卷)"))
        assertEquals("第37章", episodeDisplayLabel("第37章", "集"))
    }
}
