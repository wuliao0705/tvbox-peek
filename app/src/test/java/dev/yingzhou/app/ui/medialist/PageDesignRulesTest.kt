package dev.yingzhou.app.ui.medialist

import dev.yingzhou.app.ui.home.detailFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全页设计升级统一规格：守住紧凑令牌不回大字/大卡/怪圆角。 */
class PageDesignRulesTest {

    @Test
    fun tokensMatchParentSpec() {
        assertEquals(12, PageDesignRules.PAGE_DP)
        assertEquals(16, PageDesignRules.SECTION_DP)
        assertEquals(7, PageDesignRules.CARD_GAP_DP)
        assertEquals(14, PageDesignRules.RADIUS_HERO_DP)
        assertEquals(12, PageDesignRules.RADIUS_CARD_DP)
        assertEquals(12, PageDesignRules.RADIUS_CONTROL_DP)
        assertEquals(18, PageDesignRules.ICON_INLINE_DP)
        assertEquals(22, PageDesignRules.ICON_STANDARD_DP)
        assertEquals(48, PageDesignRules.TOUCH_DP)
        assertEquals(0, PageDesignRules.GRID_STAGGER_DP)
        assertTrue(PageDesignRules.EMPTY_STATE_DP <= 180)
        assertTrue(PageDesignRules.LOADING_BLOCK_DP <= 60)
    }

    @Test
    fun themeValuesClampToTokens() {
        // 旧主题大圆角/宽卡距/大字号渲染时钳回令牌，导入校验范围不变。
        assertEquals(12f, PageDesignRules.radiusDp(28f), 0.001f)
        assertEquals(8f, PageDesignRules.radiusDp(24f, PageDesignRules.RADIUS_BADGE_DP), 0.001f)
        assertEquals(7f, PageDesignRules.cardGapDp(18f), 0.001f)
        assertEquals(4f, PageDesignRules.cardGapDp(2f), 0.001f)
        assertEquals(14, PageDesignRules.pageInsetDp(28f))
        assertEquals(10, PageDesignRules.pageInsetDp(4f))
        assertEquals(14, PageDesignRules.pageInsetDp(16f))
        assertEquals(34f, PageDesignRules.heroTitleSp(34f), 0.001f)
        assertEquals(38f, PageDesignRules.heroTitleSp(48f), 0.001f)
        assertEquals(14f, PageDesignRules.cardTitleSp(22f), 0.001f)
        assertEquals(17f, PageDesignRules.cardTitleSp(22f, featured = true), 0.001f)
        assertEquals(11.5f, PageDesignRules.cardMetaSp(17f), 0.001f)
        assertEquals(34f, PageDesignRules.heroTitleSp(Float.NaN), 0.001f)
    }

    @Test
    fun thumbTargetsAndRowsStayCompact() {
        assertEquals(48, PageDesignRules.touchDp(36))
        assertEquals(52, PageDesignRules.touchDp(52))
        assertEquals(52, PageDesignRules.rowMinHeightDp(hasSubtitle = false))
        assertEquals(60, PageDesignRules.rowMinHeightDp(hasSubtitle = true))
        assertTrue(PageDesignRules.SECTION_TITLE_SP <= 16f)
        assertTrue(PageDesignRules.SECTION_INDEX_SP <= 18f)
        assertTrue(PageDesignRules.NON_HERO_TITLE_MAX_SP <= 17f)
        assertTrue(PageDesignRules.RANK_NUMBER_SP <= 20f)
    }

    @Test
    fun homeDetailDefaultsAlignTokens() {
        assertEquals(12.0, detailFields.getValue("pageInsetDp").default, 0.001)
        assertEquals(7.0, detailFields.getValue("columnGapDp").default, 0.001)
        assertEquals(7.0, detailFields.getValue("rowGapDp").default, 0.001)
        assertEquals(12.0, detailFields.getValue("cardRadius").default, 0.001)
        assertEquals(12.0, detailFields.getValue("tagRadiusDp").default, 0.001)
        assertEquals(12.0, detailFields.getValue("filterRadiusDp").default, 0.001)
        assertEquals(6.0, detailFields.getValue("tagGapDp").default, 0.001)
        assertTrue(detailFields.getValue("heroTitleSp").default <= 20.0)
        assertTrue(detailFields.getValue("tagMiniHeightDp").default <= 50.0)
    }
}
