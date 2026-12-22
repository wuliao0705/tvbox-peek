package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化27-A：首次使用无接口时首页空态主行动必须是添加接口，不是刷新。 */
class JourneyRulesTest {

    @Test
    fun `no interface at all guides to add interface`() {
        assertEquals(
            JourneyRules.HomeEmptyAction.ADD_INTERFACE,
            JourneyRules.homeEmptyAction(0, 0, hasCms = false, hasActiveSource = false, preview = false),
        )
    }

    @Test
    fun `any configured entry falls back to refresh`() {
        val refresh = JourneyRules.HomeEmptyAction.REFRESH
        assertEquals(refresh, JourneyRules.homeEmptyAction(1, 0, false, false, false))
        assertEquals(refresh, JourneyRules.homeEmptyAction(0, 2, false, false, false))
        assertEquals(refresh, JourneyRules.homeEmptyAction(0, 0, true, false, false))
        assertEquals(refresh, JourneyRules.homeEmptyAction(0, 0, false, true, false))
    }

    @Test
    fun `preview never shows an action`() {
        assertEquals(
            JourneyRules.HomeEmptyAction.NONE,
            JourneyRules.homeEmptyAction(0, 0, false, false, preview = true),
        )
    }

    @Test
    fun `search empty hint distinguishes unconfigured from stale catalog`() {
        assertTrue(JourneyRules.searchCatalogEmptyHint(false).contains("添加接口"))
        assertTrue(JourneyRules.searchCatalogEmptyHint(true).contains("刷新"))
    }
}
