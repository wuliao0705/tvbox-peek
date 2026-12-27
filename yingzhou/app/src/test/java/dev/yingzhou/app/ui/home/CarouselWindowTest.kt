package dev.yingzhou.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarouselWindowTest {
    @Test fun `没配间隔默认六秒自动滑`() {
        assertEquals(6L, CarouselWindow.autoIntervalSec(false, 0f))
    }
    @Test fun `主题显式零是手动`() {
        assertNull(CarouselWindow.autoIntervalSec(true, 0f))
    }
    @Test fun `正数钳到二至十五秒`() {
        assertEquals(2L, CarouselWindow.autoIntervalSec(true, 1f))
        assertEquals(8L, CarouselWindow.autoIntervalSec(true, 8f))
        assertEquals(15L, CarouselWindow.autoIntervalSec(true, 99f))
    }
}
