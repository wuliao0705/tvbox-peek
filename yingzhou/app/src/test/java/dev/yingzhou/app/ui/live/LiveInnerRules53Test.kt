package dev.yingzhou.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Test

// 内页重设53·路C：直播横竖屏列数。本机无 Java，未运行，随攒版打包跑全量。
class LiveInnerRules53Test {
    @Test fun gridColumns() {
        assertEquals(2, liveGridColumns(360))
        assertEquals(2, liveGridColumns(599))
        assertEquals(3, liveGridColumns(600))
        assertEquals(3, liveGridColumns(899))
        assertEquals(4, liveGridColumns(900))
        assertEquals(4, liveGridColumns(1280))
    }

    @Test fun listColumnsLandscapeDouble() {
        assertEquals(1, liveListColumns(360))
        assertEquals(1, liveListColumns(719))
        assertEquals(2, liveListColumns(720))
        assertEquals(2, liveListColumns(1080))
    }

    @Test fun minTouch() {
        assertEquals(48, LIVE_INNER_MIN_TOUCH_DP)
    }
}
