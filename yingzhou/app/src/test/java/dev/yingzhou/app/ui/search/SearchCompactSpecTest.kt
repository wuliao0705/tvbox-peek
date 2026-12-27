package dev.yingzhou.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 搜索页定稿预览紧凑规格：守住不回大搜索框/大分段/大卡。 */
class SearchCompactSpecTest {

    @Test fun compactHeightsStaySmall() {
        assertTrue(SearchCompactSpec.SEARCH_BOX_DP <= 48)
        assertTrue(SearchCompactSpec.TOOL_CHIP_DP in 36..40)
        assertTrue(SearchCompactSpec.SEGMENT_DP in 36..40)
        assertTrue(SearchCompactSpec.HISTORY_CHIP_DP in 40..44)
        assertTrue(SearchCompactSpec.BEST_STRIP_DP <= 44)
        assertEquals(54, SearchCompactSpec.LIST_POSTER_DP)
    }

    @Test fun placeholderShowsFullTitleNotBlank() {
        assertEquals("女先行者", posterPlaceholderTitle("女先行者"))
        assertEquals("女人三十一枝花", posterPlaceholderTitle(" 女人三十一枝花 "))
        assertEquals(12, posterPlaceholderTitle("一二三四五六七八九十甲乙丙丁").length)
        assertEquals("", posterPlaceholderTitle("  "))
    }
}
