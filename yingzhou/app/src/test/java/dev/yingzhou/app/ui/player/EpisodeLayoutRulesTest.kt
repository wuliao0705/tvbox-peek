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
        // 31 集第二段只有第 31 集；极端总数不溢出。
        assertEquals(2, EpisodeLayoutRules.segmentCount(31))
        assertEquals(30..30, EpisodeLayoutRules.segmentRange(31, 1))
        assertEquals("31–31", EpisodeLayoutRules.segmentLabel(31, 1))
        assertEquals(71_582_789, EpisodeLayoutRules.segmentCount(Int.MAX_VALUE))
        assertEquals(2_147_483_640..2_147_483_646,
            EpisodeLayoutRules.segmentRange(Int.MAX_VALUE, Int.MAX_VALUE))
    }

    @Test fun numericEpisodesUseCellsLongTitlesUseRows() {
        assertFalse(EpisodeLayoutRules.useRows(listOf("第1集", "第2集", "第47集")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("正片")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("852P")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("01 开场", "02 发展")))
        assertTrue(EpisodeLayoutRules.useRows(listOf("第1集", "番外篇")))
    }

    @Test fun autoExpandOnlyWhenSelectedInSegmentBeyondPreview() {
        // 续播第95集浏览第1段不展开；浏览第4段且在预览外才展开。
        assertFalse(EpisodeLayoutRules.shouldAutoExpand(94, 0..29, 12))
        assertFalse(EpisodeLayoutRules.shouldAutoExpand(94, 90..119, 12)) // 段内第5集在预览内
        assertTrue(EpisodeLayoutRules.shouldAutoExpand(109, 90..119, 12))
        assertTrue(EpisodeLayoutRules.shouldAutoExpand(19, 0..29, 12)) // 同段后到
        assertFalse(EpisodeLayoutRules.shouldAutoExpand(11, 0..29, 12))
        assertTrue(EpisodeLayoutRules.shouldAutoExpand(6, 0..29, 6)) // 长标题预览6
    }

    @Test fun scrollTargetLocatesCurrentOrSegmentHead() {
        assertEquals(28, EpisodeLayoutRules.scrollTarget(true, 28, 0..29))
        assertEquals(3, EpisodeLayoutRules.gridRowTarget(true, 28, 0..29)) // 八列：28/8=3
        assertEquals(0, EpisodeLayoutRules.gridRowTarget(true, 5, 0..29))
        // 浏览非播放段/非播放线路回段首，不继承上段滚动位。
        assertEquals(0, EpisodeLayoutRules.scrollTarget(true, 24, 30..59))
        assertEquals(0, EpisodeLayoutRules.scrollTarget(false, 28, 0..29))
        assertEquals(0, EpisodeLayoutRules.gridRowTarget(false, 28, 0..29))
    }

    @Test fun gridColumnsShrinkForNarrowWindowFontAndLongNumbers() {
        // 常规屏两位数 8 列封顶（与详情页 38dp 基宽同口径）。
        assertEquals(8, EpisodeLayoutRules.gridColumns(360f, 1f, 2))
        assertEquals(8, EpisodeLayoutRules.gridColumns(800f, 1f, 2))
        // 小窗 240dp 减列，不把 8 格硬挤截断。
        assertEquals(5, EpisodeLayoutRules.gridColumns(240f, 1f, 2))
        // 大字体减列。
        assertEquals(4, EpisodeLayoutRules.gridColumns(360f, 2f, 2))
        // 三/四位集号基宽变大再减列。
        assertEquals(6, EpisodeLayoutRules.gridColumns(360f, 1f, 3))
        assertEquals(5, EpisodeLayoutRules.gridColumns(360f, 1f, 4))
        // 极窄至少 1 列；宽度未知回退 8 列。
        assertEquals(1, EpisodeLayoutRules.gridColumns(30f, 1f, 2))
        assertEquals(8, EpisodeLayoutRules.gridColumns(0f, 1f, 2))
        // 行号换算跟随实际列数。
        assertEquals(5, EpisodeLayoutRules.gridRowTarget(true, 28, 0..29, 5))
        assertEquals(3, EpisodeLayoutRules.gridRowTarget(true, 28, 0..29))
    }

    @Test fun cellLabelCompactsOnlyNumeric() {
        assertEquals("47", EpisodeLayoutRules.cellLabel("第47集", 46))
        assertEquals("正片", EpisodeLayoutRules.cellLabel("正片", 0))
        assertEquals("852P", EpisodeLayoutRules.cellLabel("852P", 0))
        assertEquals("3", EpisodeLayoutRules.cellLabel("", 2))
    }
}
