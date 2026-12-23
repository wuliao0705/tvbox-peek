package dev.yingzhou.app.ui.drama

import org.junit.Assert.assertEquals
import org.junit.Test

// 内页重设53·路C：短剧网格列数。本机无 Java，未运行，随攒版打包跑全量。
class DramaInnerRules53Test {
    @Test fun posterColumns() {
        // 竖屏 360 宽、108 格：三列。
        assertEquals(3, dramaPosterColumns(360, 108))
        // 横屏 900 宽同格：七列（横屏必加列）。
        assertEquals(7, dramaPosterColumns(900, 108))
        // 窄屏至少两列，超宽至多八列。
        assertEquals(2, dramaPosterColumns(200, 108))
        assertEquals(8, dramaPosterColumns(2000, 108))
        // 源未声明格宽回落 108；宽度未知回落两列。
        assertEquals(3, dramaPosterColumns(360, 0))
        assertEquals(2, dramaPosterColumns(0, 108))
    }

    @Test fun minTouch() {
        assertEquals(48, DRAMA_INNER_MIN_TOUCH_DP)
    }
}
