package dev.yingzhou.app.ui.medialist

import org.junit.Assert.assertEquals
import org.junit.Test

class InnerPageRulesTest {
    @Test fun `网格横屏增列列表恒单列`() {
        assertEquals(2, InnerPageRules.gridColumns(390, 2))
        assertEquals(3, InnerPageRules.gridColumns(800, 2))
        assertEquals(4, InnerPageRules.gridColumns(1200, 2))
        assertEquals(3, InnerPageRules.gridColumns(390, 3))
        assertEquals(4, InnerPageRules.gridColumns(800, 3))
        assertEquals(5, InnerPageRules.gridColumns(1200, 3))
        assertEquals(1, InnerPageRules.gridColumns(1200, 1))
        assertEquals(6, InnerPageRules.gridColumns(1600, 6))
    }

    @Test fun `弹层列数随宽度`() {
        assertEquals(2, InnerPageRules.sheetColumns(390))
        assertEquals(3, InnerPageRules.sheetColumns(800))
        assertEquals(4, InnerPageRules.sheetColumns(1200))
    }

    @Test fun `宽屏内容收进最大宽居中`() {
        assertEquals(18, InnerPageRules.sidePaddingDp(390, 18))
        assertEquals(18, InnerPageRules.sidePaddingDp(880, 18))
        assertEquals(160, InnerPageRules.sidePaddingDp(1200, 18))
    }

    @Test fun `选中标签带对勾且不重复`() {
        assertEquals("✓ 电影", InnerPageRules.selectedLabel("电影", true))
        assertEquals("电影", InnerPageRules.selectedLabel("电影", false))
        assertEquals("✓ 电影", InnerPageRules.selectedLabel("✓ 电影", true))
        assertEquals("", InnerPageRules.selectedLabel("", true))
    }
}
