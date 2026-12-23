package dev.yingzhou.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 优化55·路D：直播页签动效方向/源管理列数。本机无 Java，未运行，随攒版打包跑全量。
class LiveZoneMotion55Test {
    @Test fun tabDirection() {
        assertEquals(1, liveTabMotionDirection(0, 1))
        assertEquals(1, liveTabMotionDirection(0, 3))
        assertEquals(-1, liveTabMotionDirection(3, 0))
        assertEquals(0, liveTabMotionDirection(2, 2))
    }

    @Test fun sourceColumnsLandscapeDouble() {
        assertEquals(1, liveSourceColumns(360))
        assertEquals(1, liveSourceColumns(719))
        assertEquals(2, liveSourceColumns(720))
        assertEquals(2, liveSourceColumns(1080))
    }

    @Test fun motionSpecSane() {
        assertTrue(LIVE_TAB_ENTER_MS in 150..350)
        assertTrue(LIVE_TAB_SLIDE_DP in 8..48)
        assertTrue(LIVE_TAB_RISE_DP in 0..24)
    }
}
