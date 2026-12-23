package dev.yingzhou.app.ui.medialist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化55 路B：货架层级规则（增列/限宽/卡宽露头/详情头图/分类副文案）。 */
class ShelfLayoutRulesTest {

    @Test
    fun sidePaddingCentersBeyondMaxWidth() {
        assertEquals(16, ShelfLayoutRules.sidePaddingDp(390, 16, ShelfLayoutRules.GRID_MAX_WIDTH_DP))
        assertEquals(16, ShelfLayoutRules.sidePaddingDp(1240, 16, ShelfLayoutRules.GRID_MAX_WIDTH_DP))
        assertEquals(180, ShelfLayoutRules.sidePaddingDp(1600, 16, ShelfLayoutRules.GRID_MAX_WIDTH_DP))
        // 详情阅读宽 880：横屏 1200 收进居中，竖屏不动。
        assertEquals(18, ShelfLayoutRules.sidePaddingDp(390, 18, ShelfLayoutRules.DETAIL_MAX_WIDTH_DP))
        assertEquals(160, ShelfLayoutRules.sidePaddingDp(1200, 18, ShelfLayoutRules.DETAIL_MAX_WIDTH_DP))
        assertEquals(16, ShelfLayoutRules.sidePaddingDp(0, 16, ShelfLayoutRules.GRID_MAX_WIDTH_DP))
    }

    @Test
    fun searchColumnsGrowInLandscape() {
        assertEquals(2, ShelfLayoutRules.searchColumns(390, 2))
        assertEquals(3, ShelfLayoutRules.searchColumns(800, 2))
        assertEquals(4, ShelfLayoutRules.searchColumns(1200, 2))
        assertEquals(3, ShelfLayoutRules.searchColumns(390, 3))
        assertEquals(4, ShelfLayoutRules.searchColumns(800, 3))
        assertEquals(5, ShelfLayoutRules.searchColumns(1200, 3))
        assertEquals(1, ShelfLayoutRules.searchColumns(1200, 1))
    }

    @Test
    fun railCardsScaleWithViewportButKeepPeek() {
        assertEquals(112, ShelfLayoutRules.railPosterWidthDp(390, lead = false))
        assertEquals(134, ShelfLayoutRules.railPosterWidthDp(390, lead = true))
        assertEquals(132, ShelfLayoutRules.railPosterWidthDp(800, lead = false))
        assertEquals(176, ShelfLayoutRules.railPosterWidthDp(1200, lead = true))
        // 窄窗（分屏）卡宽不超过视口 42%，下一张必须露头。
        assertTrue(ShelfLayoutRules.railPosterWidthDp(280, lead = true) <= 280 * 42 / 100 + 1)
        assertEquals(208, ShelfLayoutRules.railLandscapeWidthDp(390))
        assertEquals(248, ShelfLayoutRules.railLandscapeWidthDp(800))
        assertEquals(288, ShelfLayoutRules.railLandscapeWidthDp(1200))
        assertEquals(232, ShelfLayoutRules.railRankWidthDp(390))
        assertEquals(292, ShelfLayoutRules.railRankWidthDp(1200))
    }

    @Test
    fun detailHeaderLeavesActionVisibleInLandscape() {
        // 竖屏半屏口径不变。
        assertEquals(330, ShelfLayoutRules.detailHeaderHeightDp(390, 700))
        assertEquals(414, ShelfLayoutRules.detailHeaderHeightDp(390, 900))
        assertEquals(470, ShelfLayoutRules.detailHeaderHeightDp(430, 1200))
        // 横屏矮屏不再钳底 330 占满整屏。
        assertEquals(259, ShelfLayoutRules.detailHeaderHeightDp(800, 360))
        assertEquals(240, ShelfLayoutRules.detailHeaderHeightDp(640, 320))
        assertEquals(420, ShelfLayoutRules.detailHeaderHeightDp(1280, 800))
    }

    @Test
    fun episodeCardsWidenInLandscape() {
        assertEquals(176, ShelfLayoutRules.episodeCardWidthDp(390, tmdb = true))
        assertEquals(156, ShelfLayoutRules.episodeCardWidthDp(390, tmdb = false))
        assertEquals(208, ShelfLayoutRules.episodeCardWidthDp(800, tmdb = true))
        assertEquals(208, ShelfLayoutRules.episodeCardWidthDp(1200, tmdb = false))
    }

    @Test
    fun categoryMetaOnlyReportsLoadedTruth() {
        assertEquals("", ShelfLayoutRules.categoryMeta(0, hasMore = true))
        assertEquals("已加载 24 部 · 下滑继续", ShelfLayoutRules.categoryMeta(24, hasMore = true))
        assertEquals("共 24 部", ShelfLayoutRules.categoryMeta(24, hasMore = false))
    }
}
