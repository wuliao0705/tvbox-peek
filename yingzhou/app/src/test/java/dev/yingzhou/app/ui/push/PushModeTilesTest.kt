package dev.yingzhou.app.ui.push

import org.junit.Assert.assertEquals
import org.junit.Test

class PushModeTilesTest {
    @Test fun `五模式三加二瓷砖保序`() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5)), pushModeRows((1..5).toList()))
        assertEquals(listOf(listOf(1, 2)), pushModeRows(listOf(1, 2)))
    }
}

// 内页重设53·路C 追加（本机无 Java，未运行）：横屏一排五模式 + 内容限宽。
class PushInnerRules53Test {
    @Test fun wideOneRow() {
        assertEquals(3, pushModeRowSize(360))
        assertEquals(5, pushModeRowSize(720))
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5)),
            pushModeRowsForWidth((1..5).toList(), 360))
        assertEquals(listOf((1..5).toList()),
            pushModeRowsForWidth((1..5).toList(), 900))
    }

    @Test fun contentMaxWidth() {
        assertEquals(360, pushContentMaxWidthDp(360))
        assertEquals(760, pushContentMaxWidthDp(1080))
        assertEquals(760, pushContentMaxWidthDp(0))
    }
}
