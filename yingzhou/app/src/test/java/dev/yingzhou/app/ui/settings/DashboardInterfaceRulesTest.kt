package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardInterfaceRulesTest {
    @Test fun `常用宫格四项真实存在且分组剔除不重复`() {
        assertEquals(SettingsDashboardRules.QUICK_KEYS,
            SettingsDashboardRules.quickEntries().map { it.key })
        val grouped = SettingsCatalog.CATEGORIES.flatMap {
            SettingsDashboardRules.groupEntries(it.key) }.map { it.key }
        assertTrue(grouped.none { it in SettingsDashboardRules.QUICK_KEYS })
        assertEquals(SettingsCatalog.ENTRIES.size,
            grouped.size + SettingsDashboardRules.QUICK_KEYS.size)
    }
    @Test fun `日夜直达真切换`() {
        assertEquals("light", SettingsDashboardRules.toggledThemeMode("dark"))
        assertEquals("dark", SettingsDashboardRules.toggledThemeMode("light"))
        assertEquals("dark", SettingsDashboardRules.toggledThemeMode("system"))
        assertEquals("跟随系统", SettingsDashboardRules.themeModeLabel("system"))
    }
    @Test fun `接口异常置顶当前次之组内保序`() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "d", "a", "c"), orderInterfaces(ids,
            isError = { it == "b" || it == "d" }, isCurrent = { it == "a" }))
    }
    @Test fun `横幅切换下一个并回绕`() {
        assertEquals("b", nextInterfaceId(listOf("a", "b"), "a"))
        assertEquals("a", nextInterfaceId(listOf("a", "b"), "b"))
        assertNull(nextInterfaceId(listOf("a"), "a"))
    }
}
