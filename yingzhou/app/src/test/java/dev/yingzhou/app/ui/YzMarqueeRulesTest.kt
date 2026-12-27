package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 过长文字左右滚动：长剧名单行跑马灯、短剧名静态大字。 */
class YzMarqueeRulesTest {

    @Test fun `short title stays static`() {
        assertFalse(YzMarqueeRules.titleShouldMarquee("九门"))
        assertFalse(YzMarqueeRules.titleShouldMarquee("  云初令  "))
        assertFalse(YzMarqueeRules.titleShouldMarquee(""))
    }

    @Test fun `long title marquees`() {
        assertTrue(YzMarqueeRules.titleShouldMarquee(
            "这是一个非常非常长的电视剧名字需要滚动"))
    }

    @Test fun `marquee pace is readable`() {
        assertEquals(30, YzMarqueeRules.velocityDpPerSecond)
        assertTrue(YzMarqueeRules.initialDelayMs >= 1000)
        assertTrue(YzMarqueeRules.repeatDelayMs >= 1000)
    }
}
