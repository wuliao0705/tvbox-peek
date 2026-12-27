package dev.yingzhou.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全页设计升级：阅读紧凑令牌与宿主字阶/圆角阶梯对齐。本机无 JDK，未运行。 */
class ReaderCompactDesignTest {
    @Test fun titlesFitHostScale() {
        assertEquals(17f, ReaderHierarchy.PAGE_TITLE_SP, 0f)
        assertEquals(20f, ReaderHierarchy.DETAIL_TITLE_SP, 0f)
        assertTrue(ReaderHierarchy.HERO_TITLE_SP <= 16f)
        assertTrue(ReaderHierarchy.CHAPTER_TITLE_SP <= 19f)
        assertEquals(17f, ReaderHierarchy.titleSp(26f), 0f)
        assertEquals(20f, ReaderHierarchy.titleSp(26f, detail = true), 0f)
        assertEquals(15f, ReaderHierarchy.titleSp(15f), 0f)
    }
    @Test fun spacingAndRadiusSnapToLadder() {
        assertEquals(16, ReaderHierarchy.PAGE_MARGIN_DP)
        assertEquals(12, ReaderHierarchy.CARD_PADDING_DP)
        assertEquals(8, ReaderHierarchy.CARD_GAP_DP)
        assertEquals(12, ReaderHierarchy.radiusDp(10))
        assertEquals(14, ReaderHierarchy.radiusDp(16))
        assertEquals(14, ReaderHierarchy.radiusDp(15))
        assertEquals(18, ReaderHierarchy.radiusDp(22))
        assertEquals(8, ReaderHierarchy.radiusDp(6))
    }
}
