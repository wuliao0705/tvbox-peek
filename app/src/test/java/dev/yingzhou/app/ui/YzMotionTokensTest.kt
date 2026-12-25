package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 滑动动态令牌（2026-12-25 哥哥补充）：页面切换/入场错峰/横滑
 * 吸附/底栏弹簧只从 YzMotion 取值；减少动效停装饰、吸附只给
 * 等宽货架。
 */
class YzMotionTokensTest {

    @Test
    fun pageAndStaggerDurationsComeFromLadder() {
        assertEquals(YzMotion.medium2, YzMotion.pagePush)
        assertEquals(YzMotion.medium1, YzMotion.pagePop)
        assertEquals(YzMotion.medium1, YzMotion.pageFadeThrough)
        assertEquals(YzMotion.medium1, YzMotion.staggerItem)
        // 返回不慢于前进，错峰下沉克制（浮现不旅行）。
        assertTrue(YzMotion.pagePop <= YzMotion.pagePush)
        assertTrue(YzMotion.staggerRiseDp in 8f..20f)
        // 与页面转场规则同值，不两处漂移。
        assertEquals(YzMotion.pagePush,
            YzPageMotionRules.durationMs(YzNavMotion.PUSH, false))
        assertEquals(YzMotion.pagePop,
            YzPageMotionRules.durationMs(YzNavMotion.POP, false))
    }

    @Test
    fun staggerDelayCapsAndStopsWhenReduced() {
        assertEquals(0, YzMotion.staggerDelayMs(0, false))
        assertEquals(YzMotion.staggerStepMs, YzMotion.staggerDelayMs(1, false))
        // 第 9 项起封顶，长列表尾部不越等越久。
        assertEquals(YzMotion.staggerDelayMs(YzMotion.staggerMaxItems, false),
            YzMotion.staggerDelayMs(40, false))
        assertEquals(0, YzMotion.staggerDelayMs(5, true))
        assertEquals(0, YzMotion.staggerDelayMs(-3, false))
    }

    @Test
    fun shelfSnapOnlyForUniformShelves() {
        assertTrue(YzMotion.shelfSnapEnabled(uniformItemWidth = true, itemCount = 8))
        // 不等宽 chip 轨不吸附（会把长 chip 拽回、滑动发涩）。
        assertFalse(YzMotion.shelfSnapEnabled(uniformItemWidth = false, itemCount = 8))
        assertFalse(YzMotion.shelfSnapEnabled(uniformItemWidth = true, itemCount = 1))
        assertFalse(YzMotion.shelfSnapEnabled(uniformItemWidth = true, itemCount = 0))
    }

    @Test
    fun reducedMotionGates() {
        assertTrue(YzMotion.isReducedMotion(0f))
        assertFalse(YzMotion.isReducedMotion(1f))
        assertFalse(YzMotion.isReducedMotion(.5f))
        // 减少动效停轮播自动推进，手滑不受影响（门只管自动）。
        assertFalse(YzMotion.carouselAutoPlayAllowed(5, reducedMotion = true))
        assertTrue(YzMotion.carouselAutoPlayAllowed(5, reducedMotion = false))
        assertFalse(YzMotion.carouselAutoPlayAllowed(1, reducedMotion = false))
    }
}
