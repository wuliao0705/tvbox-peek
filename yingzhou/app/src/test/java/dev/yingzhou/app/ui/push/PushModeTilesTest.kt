package dev.yingzhou.app.ui.push

import org.junit.Assert.assertEquals
import org.junit.Test

class PushModeTilesTest {
    @Test fun `五模式三加二瓷砖保序`() {
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5)), pushModeRows((1..5).toList()))
        assertEquals(listOf(listOf(1, 2)), pushModeRows(listOf(1, 2)))
    }
}
