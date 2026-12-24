package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// P0-1 空宿主验收单测：无业务插件时底栏只剩主页/插件中心/设置，
// 业务入口/搜索/设置入口全消失；装上出现、停用消失；迁移期内置
// 业务区块未拆完时如实判未达空宿主。
class EmptyHostTest {
    private fun plugin(
        id: String,
        enabled: Boolean = true,
        type: YzPluginType = YzPluginType.FEATURE,
        zone: PluginZoneDecl? = null,
        slots: List<PluginSlotDecl> = emptyList(),
        settingKeys: List<String> = emptyList(),
    ) = InstalledPlugin(
        YzPluginManifest(id = id, name = id, version = "1.0.0", author = "映舟",
            type = type, capabilities = setOf("open", "search", "shelf"),
            zone = zone, slots = slots, settingKeys = settingKeys,
            permissions = setOf("storage")),
        enabled, 0L, "")

    private fun reader(enabled: Boolean = true) = plugin(
        "com.a.reader", enabled = enabled,
        zone = PluginZoneDecl("yz-reading", "阅读"),
        slots = listOf(PluginSlotDecl("search_source", "阅读搜索"),
            PluginSlotDecl("settings", "阅读设置")),
        settingKeys = listOf("fontSize"))

    @Test fun emptyHostBottomBarIsMinimumNavOnly() {
        val verdict = EmptyHost.evaluate(emptyList())
        assertTrue(verdict.isEmptyHost)
        assertEquals(listOf("home", PluginCenterRules.ZONE_ID, "settings"),
            verdict.surfaces.bottomBar.map { it.id })
        assertEquals(listOf("主页", "插件中心", "设置"),
            verdict.surfaces.bottomBar.map { it.title })
        assertTrue(verdict.surfaces.hasNoPluginSurfaces)
    }

    @Test fun disabledBusinessPluginStillEmptyHost() {
        val verdict = EmptyHost.evaluate(listOf(reader(enabled = false)))
        assertTrue(verdict.isEmptyHost)
        assertEquals(listOf("com.a.reader"), verdict.disabledBusinessPluginIds)
        assertTrue(verdict.enabledBusinessPluginIds.isEmpty())
        assertTrue(verdict.surfaces.searchSourcePluginIds.isEmpty())
        assertTrue(verdict.surfaces.settingsEntryPluginIds.isEmpty())
    }

    @Test fun enabledBusinessPluginBreaksEmptyHostAndAddsZone() {
        val verdict = EmptyHost.evaluate(listOf(reader()))
        assertFalse(verdict.isEmptyHost)
        // 区块插在插件中心之后、设置之前，最低导航恒在。
        assertEquals(listOf("home", PluginCenterRules.ZONE_ID, "yz-reading", "settings"),
            verdict.surfaces.bottomBar.map { it.id })
        assertEquals(listOf("com.a.reader"), verdict.surfaces.bottomBarPluginIds)
        assertEquals(listOf("com.a.reader"), verdict.surfaces.searchSourcePluginIds)
        assertEquals(listOf("com.a.reader"), verdict.surfaces.settingsEntryPluginIds)
    }

    @Test fun builtinBusinessZonesBlockEmptyHostVerdict() {
        // 迁移期：内置阅读/直播还在宿主，如实判未达空宿主并列清单。
        val verdict = EmptyHost.evaluate(emptyList(),
            enabledBuiltinBusinessZones = setOf("reading", "live"))
        assertFalse(verdict.isEmptyHost)
        assertEquals(listOf("live", "reading"), verdict.builtinBusinessZones)
        assertTrue(verdict.checks.any { it.contains("待拆插件") })
        // 未知 id 不混入清单。
        val verdict2 = EmptyHost.evaluate(emptyList(),
            enabledBuiltinBusinessZones = setOf("home", "settings"))
        assertTrue(verdict2.isEmptyHost)
    }

    @Test fun contentSourceAloneKeepsBusinessEmptyButSearchSurfaceCounts() {
        val sites = plugin("com.a.sites", type = YzPluginType.INTERFACE)
        val verdict = EmptyHost.evaluate(listOf(sites))
        // 内容源不带来业务区块，底栏仍是最低导航。
        assertEquals(listOf("home", PluginCenterRules.ZONE_ID, "settings"),
            verdict.surfaces.bottomBar.map { it.id })
        assertEquals(listOf("com.a.sites"), verdict.surfaces.contentSourcePluginIds)
        assertTrue(verdict.isEmptyHost)
    }

    @Test fun auxiliarySearchAndSettingsEntriesBreakEmptyHost() {
        val tool = plugin("com.a.tool", type = YzPluginType.TOOL,
            slots = listOf(PluginSlotDecl("search_source", "工具搜索")),
            settingKeys = listOf("token"))
        val verdict = EmptyHost.evaluate(listOf(tool))
        assertFalse(verdict.isEmptyHost)
        assertEquals(listOf("com.a.tool"), verdict.surfaces.searchSourcePluginIds)
        assertEquals(listOf("com.a.tool"), verdict.surfaces.settingsEntryPluginIds)
        assertTrue(verdict.checks.any { it.contains("搜索来源") })
    }

    @Test fun bottomBarPluginZonesRespectSlotLimit() {
        val plugins = (1..3).map { i ->
            plugin("com.a.z$i", zone = PluginZoneDecl("yz-z$i", "区$i", order = i))
        }
        val surfaces = EmptyHost.surfaces(plugins)
        // bottom_bar 限额 2（PluginSlots 同口径），最低导航不受影响。
        assertEquals(2, surfaces.bottomBarPluginIds.size)
        assertEquals(5, surfaces.bottomBar.size)
        assertEquals("settings", surfaces.bottomBar.last().id)
    }

    @Test fun disableHidesEverySurface() {
        val before = listOf(reader())
        assertFalse(EmptyHost.pluginFullyHidden("com.a.reader", before))
        val after = listOf(reader(enabled = false))
        assertTrue(EmptyHost.pluginFullyHidden("com.a.reader", after))
        // 卸载（表里彻底没了）同样全消失。
        assertTrue(EmptyHost.pluginFullyHidden("com.a.reader", emptyList()))
    }

    @Test fun homeAndActionEntriesTracked() {
        val p = plugin("com.a.act", type = YzPluginType.TOOL,
            slots = listOf(PluginSlotDecl("home_card", "卡片"),
                PluginSlotDecl("player_action", "倍速")))
        val surfaces = EmptyHost.surfaces(listOf(p))
        assertEquals(listOf("com.a.act"), surfaces.homeEntryPluginIds)
        assertEquals(listOf("com.a.act"), surfaces.actionEntryPluginIds)
        assertFalse(EmptyHost.evaluate(listOf(p)).isEmptyHost)
    }
}
