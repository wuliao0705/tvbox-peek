package dev.yingzhou.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 主界面上下滑动联动纯规则（录屏定稿）。 */
class HomeScrollMotionTest {
    @Test fun `进度滚过主视觉八成半满格`() {
        assertEquals(0f, HomeScrollMotionRules.progress(0, 1000), .001f)
        assertEquals(.5f, HomeScrollMotionRules.progress(425, 1000), .001f)
        assertEquals(1f, HomeScrollMotionRules.progress(850, 1000), .001f)
        assertEquals(1f, HomeScrollMotionRules.progress(5000, 1000), .001f)
        // 未测得高度恒 0，不乱变形。
        assertEquals(0f, HomeScrollMotionRules.progress(500, 0), .001f)
    }

    @Test fun `缩放与渐隐按档位`() {
        assertEquals(.92f,
            HomeScrollMotionRules.heroScale(1f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertEquals(.96f,
            HomeScrollMotionRules.heroScale(1f, CategoryMotionTier.SUBTLE), .001f)
        assertEquals(1f,
            HomeScrollMotionRules.heroScale(1f, CategoryMotionTier.OFF), .001f)
        assertEquals(.25f,
            HomeScrollMotionRules.heroAlpha(1f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertEquals(1f,
            HomeScrollMotionRules.heroAlpha(0f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertEquals(1f,
            HomeScrollMotionRules.heroAlpha(1f, CategoryMotionTier.OFF), .001f)
        // 图先退文字后淡：前 30% 进度文字全显可读。
        assertEquals(1f,
            HomeScrollMotionRules.heroAlpha(.3f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertTrue(HomeScrollMotionRules.heroAlpha(.65f, CategoryMotionTier.EXPRESSIVE) in .6f.. .8f)
        // 平滑曲线两端慢：中点 .5、起步小于线性。
        assertEquals(.5f, HomeScrollMotionRules.eased(.5f), .001f)
        assertTrue(HomeScrollMotionRules.eased(.2f) < .2f)
    }

    @Test fun `视差抵消封顶不露底`() {
        assertEquals(225f,
            HomeScrollMotionRules.heroParallaxPx(500, 1000, CategoryMotionTier.EXPRESSIVE),
            .001f)
        assertEquals(450f,
            HomeScrollMotionRules.heroParallaxPx(5000, 1000, CategoryMotionTier.EXPRESSIVE),
            .001f)
        assertEquals(0f,
            HomeScrollMotionRules.heroParallaxPx(500, 1000, CategoryMotionTier.OFF), .001f)
    }

    @Test fun `关档与减少动画恒停且叠层归零`() {
        assertTrue(HomeScrollMotionRules.enabled(CategoryMotionTier.EXPRESSIVE, false))
        assertFalse(HomeScrollMotionRules.enabled(CategoryMotionTier.OFF, false))
        assertFalse(HomeScrollMotionRules.enabled(CategoryMotionTier.EXPRESSIVE, true))
        assertEquals(24f, sheetOverlapDp(true, CategoryMotionTier.EXPRESSIVE, false).value, .001f)
        assertEquals(0f, sheetOverlapDp(false, CategoryMotionTier.EXPRESSIVE, false).value, .001f)
        assertEquals(0f, sheetOverlapDp(true, CategoryMotionTier.OFF, false).value, .001f)
        assertEquals(0f, sheetOverlapDp(true, CategoryMotionTier.EXPRESSIVE, true).value, .001f)
    }
}
