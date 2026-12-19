package dev.yingzhou.app.ui

import org.junit.Assert.*
import org.junit.Test

/** 页面转场规则：方向可读、页签不滑、减少动效只留短淡入。 */
class YzPageMotionRulesTest {
    @Test fun pushSlidesFromRightPopFromLeft() {
        assertTrue(YzPageMotionRules.startOffsetDp(YzNavMotion.PUSH, false) > 0f)
        assertTrue(YzPageMotionRules.startOffsetDp(YzNavMotion.POP, false) < 0f)
        assertEquals(
            YzPageMotionRules.startOffsetDp(YzNavMotion.PUSH, false),
            -YzPageMotionRules.startOffsetDp(YzNavMotion.POP, false), .01f)
    }

    @Test fun fadeThroughDoesNotSlideButScalesSlightly() {
        assertEquals(0f,
            YzPageMotionRules.startOffsetDp(YzNavMotion.FADE_THROUGH, false), .01f)
        val scale = YzPageMotionRules.startScale(YzNavMotion.FADE_THROUGH, false)
        assertTrue(scale in .95f..1f)
        assertEquals(1f, YzPageMotionRules.startScale(YzNavMotion.PUSH, false), .01f)
        assertEquals(1f, YzPageMotionRules.startScale(YzNavMotion.POP, false), .01f)
    }

    @Test fun reducedMotionRemovesTravelAndShortens() {
        for (motion in YzNavMotion.entries) {
            assertEquals(0f, YzPageMotionRules.startOffsetDp(motion, true), .01f)
            assertEquals(1f, YzPageMotionRules.startScale(motion, true), .01f)
            assertTrue(YzPageMotionRules.durationMs(motion, true) <
                YzPageMotionRules.durationMs(motion, false))
        }
    }

    @Test fun returnIsNotSlowerThanForward() {
        assertTrue(YzPageMotionRules.durationMs(YzNavMotion.POP, false) <=
            YzPageMotionRules.durationMs(YzNavMotion.PUSH, false))
        assertTrue(YzPageMotionRules.durationMs(YzNavMotion.FADE_THROUGH, false) <=
            YzPageMotionRules.durationMs(YzNavMotion.PUSH, false))
    }
}
