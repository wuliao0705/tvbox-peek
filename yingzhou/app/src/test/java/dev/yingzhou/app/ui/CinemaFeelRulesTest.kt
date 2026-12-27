package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 电影氛围感觉对齐（2026-12-25 哥哥补充「视频的那个感觉」）：
 * 详情背景上滑缩放/视差/渐隐、头图渐隐、侧边暗角与紧凑分区距
 * 只从 CinemaFeelRules 取值；减少动画停联动、静态层级不变。
 */
class CinemaFeelRulesTest {

    @Test
    fun progressClampsAndHandlesUnmeasured() {
        assertEquals(0f, CinemaFeelRules.progress(0, 1000), 0f)
        assertEquals(.5f, CinemaFeelRules.progress(500, 1000), .001f)
        assertEquals(1f, CinemaFeelRules.progress(2000, 1000), 0f)
        assertEquals(0f, CinemaFeelRules.progress(500, 0), 0f)
        assertEquals(0f, CinemaFeelRules.progress(-10, 1000), 0f)
    }

    @Test
    fun backdropScaleRecoversAndAlphaDissolvesToFloor() {
        assertEquals(CinemaFeelRules.BACKDROP_SCALE_FROM,
            CinemaFeelRules.backdropScale(0f), .001f)
        assertEquals(1f, CinemaFeelRules.backdropScale(1f), .001f)
        // 单调回收，不中途反弹放大。
        assertTrue(CinemaFeelRules.backdropScale(.5f) in 1f..CinemaFeelRules.BACKDROP_SCALE_FROM)
        assertEquals(1f, CinemaFeelRules.backdropAlpha(0f), .001f)
        assertEquals(CinemaFeelRules.BACKDROP_ALPHA_MIN,
            CinemaFeelRules.backdropAlpha(1f), .001f)
        // 渐隐留底不全黑：下限在 .3–.6 的氛围气息区间。
        assertTrue(CinemaFeelRules.BACKDROP_ALPHA_MIN in .3f.. .6f)
    }

    @Test
    fun backdropParallaxIsSlowerThanContentAndCapped() {
        assertEquals(0f, CinemaFeelRules.backdropParallaxPx(0, 200f), 0f)
        // 跟走比例小于内容本身（视差纵深），方向上移为负。
        val mid = CinemaFeelRules.backdropParallaxPx(500, 200f)
        assertTrue(mid < 0f && -mid < 500f)
        assertEquals(-200f, CinemaFeelRules.backdropParallaxPx(100000, 200f), .001f)
        assertEquals(0f, CinemaFeelRules.backdropParallaxPx(500, 0f), 0f)
    }

    @Test
    fun headerFadesFasterThanBackdrop() {
        assertEquals(1f, CinemaFeelRules.headerAlpha(0f), .001f)
        assertEquals(CinemaFeelRules.HEADER_ALPHA_MIN,
            CinemaFeelRules.headerAlpha(1f), .001f)
        // 同进度头图比背景淡得更多，不与下方分区硬叠字。
        assertTrue(CinemaFeelRules.headerAlpha(.5f) <
            CinemaFeelRules.backdropAlpha(.5f))
    }

    @Test
    fun scrollPxAlignsToHeaderItem() {
        // 头图上方有前置项：未滚到头图恒 0，不提前变形。
        assertEquals(0, CinemaFeelRules.scrollPx(0, 300, headerItemIndex = 1, fadePx = 1000))
        assertEquals(300, CinemaFeelRules.scrollPx(1, 300, headerItemIndex = 1, fadePx = 1000))
        // 滚过头图满程。
        assertEquals(1000, CinemaFeelRules.scrollPx(2, 0, headerItemIndex = 1, fadePx = 1000))
        assertEquals(0, CinemaFeelRules.scrollPx(0, -5, headerItemIndex = 0, fadePx = 1000))
    }

    @Test
    fun vignetteAndCompactGapsStayInFeelRange() {
        // 暗角压得住两侧又不糊中央：.25–.5。
        assertTrue(CinemaFeelRules.VIGNETTE_SIDE_ALPHA in .25f.. .5f)
        // 紧凑无大留白：分区距明显小于旧 22dp，且不贴脸（≥10）。
        assertTrue(CinemaFeelRules.SECTION_GAP_DP in 10f..16f)
        assertTrue(CinemaFeelRules.DETAIL_SECTION_TOP_DP in 10f..16f)
        assertTrue(CinemaFeelRules.SECTION_GAP_DP < YzSpace.sectionGap.value)
    }

    @Test
    fun reducedMotionStopsLinkage() {
        assertTrue(CinemaFeelRules.enabled(reducedMotion = false))
        assertFalse(CinemaFeelRules.enabled(reducedMotion = true))
    }
}
