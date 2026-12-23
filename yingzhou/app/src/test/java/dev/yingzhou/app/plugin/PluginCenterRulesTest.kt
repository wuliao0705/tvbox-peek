package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 优化38 插件中心特色区块单测（只写不运行，随打包跑全量）：
// 自有底栏页签与优化36 统一口径、索引映射、总览计数、更新候选、
// 权限摘要、入口文案单源。
class PluginCenterRulesTest {
    private fun plugin(
        id: String, enabled: Boolean = true,
        permissions: Set<String> = setOf("storage"),
        updateUrl: String = "",
        zone: PluginZoneDecl? = null,
        domains: List<String> = emptyList(),
    ) = InstalledPlugin(
        YzPluginManifest(id = id, name = id, version = "1.0.0", author = "映舟",
            type = YzPluginType.FEATURE, capabilities = setOf("open"),
            permissions = permissions, updateUrl = updateUrl, zone = zone,
            networkDomains = domains),
        enabled, 0L, "")

    @Test fun bottomBarFollowsUnifiedZoneSpec() {
        // 已装/导入/区块/更新 4 页签 + 返回主页 = 5 键，落 36 的 4–5 区间。
        assertEquals(
            listOf("已装" to "plug", "导入" to "download",
                "区块" to "layers", "更新" to "refresh"),
            PluginCenterRules.bottomTabs)
        assertEquals(5, PluginCenterRules.bottomKeyCount)
        assertTrue(PluginCenterRules.bottomBarCompliant())
        // 页签不冒名返回主页（逃生口只能宿主补）。
        assertTrue(PluginCenterRules.bottomTabs.none {
            it.first == ZoneModules.RETURN_HOME_TITLE })
    }

    @Test fun indexMappingAndExit() {
        assertEquals(PluginCenterTab.INSTALLED, PluginCenterRules.tabForIndex(0))
        assertEquals(PluginCenterTab.IMPORT, PluginCenterRules.tabForIndex(1))
        assertEquals(PluginCenterTab.ZONES, PluginCenterRules.tabForIndex(2))
        assertEquals(PluginCenterTab.UPDATES, PluginCenterRules.tabForIndex(3))
        // 末位是返回主页退出动作，不是页签；越界不误选。
        assertNull(PluginCenterRules.tabForIndex(4))
        assertTrue(PluginCenterRules.isExitIndex(4))
        assertFalse(PluginCenterRules.isExitIndex(3))
        assertNull(PluginCenterRules.tabForIndex(-1))
        assertFalse(PluginCenterRules.isExitIndex(-1))
    }

    @Test fun summaryCountsRealState() {
        val plugins = listOf(
            plugin("com.a.one", enabled = true, permissions = setOf("network"),
                updateUrl = "https://example.com/a.yzp",
                zone = PluginZoneDecl("yz-a", "甲区块")),
            plugin("com.a.two", enabled = false),
            // 旧包无权限声明按遗留兼容 network+storage，计入危险权限。
            plugin("com.a.three", enabled = true, permissions = emptySet()),
        )
        val summary = PluginCenterRules.summarize(plugins)
        assertEquals(3, summary.total)
        assertEquals(2, summary.enabled)
        assertEquals(1, summary.disabled)
        assertEquals(1, summary.zonePlugins)
        assertEquals(1, summary.updatable)
        assertEquals(2, summary.dangerous)
        assertEquals(PluginCenterRules.Summary(0, 0, 0, 0, 0, 0),
            PluginCenterRules.summarize(emptyList()))
    }

    @Test fun updateCandidatesOnlyDeclared() {
        val plugins = listOf(
            plugin("com.a.one", updateUrl = "https://example.com/a.yzp"),
            plugin("com.a.two"),
            plugin("com.a.three", updateUrl = "  "),
        )
        assertEquals(listOf("com.a.one"),
            PluginCenterRules.updateCandidates(plugins).map { it.manifest.id })
    }

    @Test fun permissionSummaryShowsLabelsDomainsAndLegacy() {
        val declared = PluginCenterRules.permissionSummary(
            plugin("com.a.one", permissions = setOf("network", "storage"),
                domains = listOf("example.com")).manifest)
        assertTrue(declared.contains("访问网络（仅声明域名）"))
        assertTrue(declared.contains("插件私有存储"))
        assertTrue(declared.contains("可访问域名：example.com"))
        assertFalse(declared.contains("遗留兼容"))

        val legacy = PluginCenterRules.permissionSummary(
            plugin("com.a.two", permissions = emptySet()).manifest)
        assertTrue(legacy.contains("遗留兼容"))
    }

    @Test fun entryIdentityIsProminentAndStable() {
        // 入口文案单源：船舱菜单首位与设置目录同一落点同一叫法。
        assertEquals("插件中心", PluginCenterRules.TITLE)
        assertEquals("映舟特色区块", PluginCenterRules.EYEBROW)
        assertTrue(PluginCenterRules.ENTRY_LABEL.contains("插件中心"))
        assertTrue(PluginCenterRules.ENTRY_LABEL.contains("特色区块"))
        assertEquals("plug", PluginCenterRules.ENTRY_ICON)
    }
}
