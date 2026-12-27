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

    @Test fun `背景下滑慢慢显示不一次性全显`() {
        // 顶部进度 0、滚过整个主视觉才满格，中途单调渐增。
        assertEquals(0f, HomeScrollMotionRules.backdropRevealProgress(0, 1000), .001f)
        assertEquals(.5f, HomeScrollMotionRules.backdropRevealProgress(500, 1000), .001f)
        assertEquals(1f, HomeScrollMotionRules.backdropRevealProgress(1000, 1000), .001f)
        assertEquals(1f, HomeScrollMotionRules.backdropRevealProgress(5000, 1000), .001f)
        // 顶部只淡淡一层不抢内容，下滑升到原强度不超。
        assertEquals(.10f, HomeScrollMotionRules.backdropAlpha(
            0f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertEquals(1f, HomeScrollMotionRules.backdropAlpha(
            1f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertTrue(HomeScrollMotionRules.backdropAlpha(
            .25f, CategoryMotionTier.EXPRESSIVE) <
            HomeScrollMotionRules.backdropAlpha(.75f, CategoryMotionTier.EXPRESSIVE))
        // 缩放顶部微放大、下滑落回 1；关档恒静态原样。
        assertEquals(1.10f, HomeScrollMotionRules.backdropScale(
            0f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertEquals(1f, HomeScrollMotionRules.backdropScale(
            1f, CategoryMotionTier.EXPRESSIVE), .001f)
        assertEquals(1f, HomeScrollMotionRules.backdropAlpha(
            0f, CategoryMotionTier.OFF), .001f)
        assertEquals(1f, HomeScrollMotionRules.backdropScale(
            0f, CategoryMotionTier.OFF), .001f)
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
