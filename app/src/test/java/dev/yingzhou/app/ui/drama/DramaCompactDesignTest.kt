package dev.yingzhou.app.ui.drama

import org.junit.Assert.assertEquals
import org.junit.Test

/** 全页设计升级：导入源深黑深蓝+暖金橙与紧凑令牌。本机无 JDK，未运行。 */
class DramaCompactDesignTest {
    @Test fun oneThemeColors() {
        assertEquals(0xFF121110L, DRAMA_STAGE_ARGB)
        assertEquals(0xFF1D1B18L, DRAMA_SURFACE_ARGB)
        assertEquals(0xFFF2C572L, DRAMA_SPARK_ARGB)
    }
    @Test fun compactTokens() {
        assertEquals(16, DRAMA_PAGE_MARGIN_DP)
        assertEquals(12, DRAMA_CARD_PADDING_DP)
        assertEquals(18, dramaRadiusDp(26))
        assertEquals(17f, dramaTitleSp(24f), 0f)
        assertEquals(20f, dramaTitleSp(25f, stage = true), 0f)
    }
}
