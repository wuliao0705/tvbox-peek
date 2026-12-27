package dev.yingzhou.app.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

/** 优化55 路B：首页网格横屏增列（默认主题也生效）、竖屏不砍用户列数。 */
class HomeColumnsViewportTest {

    @Test
    fun `默认三列竖屏保持横屏逐档增列`() {
        val spec = HomeLayoutSpec()
        assertEquals(3, spec.columnsForViewport(360f))
        assertEquals(3, spec.columnsForViewport(390f))
        // 600dp 横屏 4 列（旧版默认主题 detail 未激活时恒 3 列大卡）。
        assertEquals(4, spec.columnsForViewport(600f))
        assertEquals(5, spec.columnsForViewport(800f))
        assertEquals(6, spec.columnsForViewport(960f))
        assertEquals(7, spec.columnsForViewport(1280f))
    }

    @Test
    fun `横卡与列表宽屏口径`() {
        val landscape = HomeLayoutSpec(cardStyle = "landscape", gridColumns = 2)
        assertEquals(2, landscape.columnsForViewport(800f))
        assertEquals(3, landscape.columnsForViewport(960f))
        val list = HomeLayoutSpec(cardStyle = "list")
        assertEquals(1, list.columnsForViewport(1200f))
    }

    @Test
    fun `经典四列手机真生效不被最小卡宽砍回三列`() {
        // 此前最小卡宽 96 时 360-430dp 选 4 列恒算出 3 列。
        assertEquals(4, HomeLayoutSpec(gridColumns = 4).columnsForViewport(360f))
        assertEquals(4, HomeLayoutSpec(gridColumns = 4).columnsForViewport(393f))
        assertEquals(4, HomeLayoutSpec(
            cardStyle = "square", gridColumns = 4).columnsForViewport(360f))
        assertEquals(2, HomeLayoutSpec(gridColumns = 2).columnsForViewport(360f))
    }

    @Test
    fun `异常宽度回退用户列数`() {
        val spec = HomeLayoutSpec(gridColumns = 2)
        assertEquals(2, spec.columnsForViewport(0f))
        assertEquals(2, spec.columnsForViewport(Float.NaN))
    }
}
