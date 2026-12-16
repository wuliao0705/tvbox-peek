package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeLayoutRulesTest {

    @Test fun segmentsSplitEveryThirty() {
        assertEquals(0, EpisodeLayoutRules.segmentCount(0))
        assertEquals(1, EpisodeLayoutRules.segmentCount(1))
        assertEquals(1, EpisodeLayoutRules.segmentCount(30))
        assertEquals(2, EpisodeLayoutRules.segmentCount(47))
        assertEquals(0..29, EpisodeLayoutRules.segmentRange(47, 0))
        assertEquals(30..46, EpisodeLayoutRules.segmentRange(47, 1))
        assertEquals("1–30", EpisodeLayoutRules.segmentLabel(47, 0))
        assertEquals("31–47", EpisodeLayoutRules.segmentLabel(47, 1))
        assertEquals(1, EpisodeLayoutRules.segmentOf(46))
        assertEquals(0, EpisodeLayoutRules.segmentOf(0))
        // 越界段钳到最后一段，不崩。
        assertEquals(30..46, EpisodeLayoutRules.segmentRange(47, 99))
        assertTrue(EpisodeLayoutRules.segmentRange(0, 0).isEmpty())
    }

    @Test fun numericEpisodesUseCellsLongTitlesUseRows() {
        assertFalse(EpisodeLayoutRules.useRows(listOf("第1集", "第2集", "第47集")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("正片")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("852P")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("01 开场", "02 发展")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("第1集", "番外篇")))
    }

    @Test fun cellLabelCompactsOnlyNumeric() {
        assertEquals("47", EpisodeLayoutRules.cellLabel("第47集", 46))
        assertEquals("正片", EpisodeLayoutRules.cellLabel("正片", 0))
        assertEquals("852P", EpisodeLayoutRules.cellLabel("852P", 0))
        assertEquals("3", EpisodeLayoutRules.cellLabel("", 2))
    }
}
