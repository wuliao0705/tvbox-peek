package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 重置根底栏单测：底栏只主页+设置，阅读/音乐/直播/导入源/插件
// 中心装插件启用才出现，未装（含内置区块）不占栏，停用消失。
class RootBarDynamicTest {
    private fun plugin(
        id: String,
        enabled: Boolean = true,
        zone: PluginZoneDecl? = null,
        slots: List<PluginSlotDecl> = emptyList(),
        type: YzPluginType = YzPluginType.FEATURE,
    ) = InstalledPlugin(
        YzPluginManifest(id = id, name = id, version = "1.0.0", author = "映舟",
            type = type, capabilities = setOf("open"),
            permissions = setOf("storage"), zone = zone, slots = slots),
        enabled, 0L, "")

    private fun registry(
        disabledBuiltin: Set<String> = emptySet(),
        plugins: List<InstalledPlugin> = emptyList(),
    ) = ZoneModules.registry("0.16.39", disabledBuiltin, plugins)

    private fun ids(result: RootBarDynamic.Result) = result.items.map { it.id }

    @Test fun emptyRegistryStillMinimumNav() {
        val result = RootBarDynamic.compose(emptyList())
        assertEquals(listOf("home", "settings"), ids(result))
        assertEquals(listOf("主页", "设置"), result.items.map { it.title })
        assertTrue(result.isEmptyHostBar)
        assertTrue(result.overflowZoneIds.isEmpty())
    }

    @Test fun builtinZonesNeverOccupyRootBar() {
        // 内置阅读/直播/音乐/导入源全启用也未装插件：底栏只两键。
        val result = RootBarDynamic.compose(registry())
        assertEquals(listOf("home", "settings"), ids(result))
        assertTrue(result.isEmptyHostBar)
        assertEquals(listOf("home", "settings"), result.selectableIds)
    }

    @Test fun fiveInstallableZonesFillBarWhenEnabled() {
        val plugins = PluginRepositoryRules.INSTALLABLE_ZONES.map { zone ->
            plugin(zone.pluginId,
                zone = PluginZoneDecl(zone.canonicalZoneId, zone.title,
                    zone.icon, 10))
        }
        val result = RootBarDynamic.compose(registry(plugins = plugins))
        assertEquals(7, result.items.size)
        assertEquals("home", result.items.first().id)
        assertEquals("settings", result.items.last().id)
        assertEquals(
            PluginRepositoryRules.INSTALLABLE_ZONES.map { it.canonicalZoneId }
                .toSet(),
            ids(result).drop(1).dropLast(1).toSet())
        assertFalse(result.isEmptyHostBar)
        assertTrue(result.overflowZoneIds.isEmpty())
        // 插件中心区块是动作键，点按进仓库页。
        val center = result.item(PluginRepositoryRules.CENTER_ZONE_ID)!!
        assertEquals(RootBarDynamic.Kind.HOST_PLUGIN_CENTER, center.kind)
        assertTrue(center.isAction)
        assertEquals("插件中心", center.title)
    }

    @Test fun disabledOrUninstalledPluginZoneDisappears() {
        val reader = plugin("com.yingzhou.reader",
            zone = PluginZoneDecl("yz-reading", "阅读", "book", 10))
        val on = RootBarDynamic.compose(registry(plugins = listOf(reader)))
        assertEquals(listOf("home", "yz-reading", "settings"), ids(on))
        val off = RootBarDynamic.compose(
            registry(plugins = listOf(reader.copy(enabled = false))))
        assertEquals(listOf("home", "settings"), ids(off))
        assertTrue(off.isEmptyHostBar)
        val uninstalled = RootBarDynamic.compose(registry())
        assertTrue("yz-reading" !in ids(uninstalled))
    }

    @Test fun pluginWithoutZoneDoesNotAddRootKey() {
        val sites = plugin("com.a.sites", type = YzPluginType.INTERFACE)
        val tool = plugin("com.a.tool",
            slots = listOf(PluginSlotDecl("home_card", "工具卡")))
        val result = RootBarDynamic.compose(
            registry(plugins = listOf(sites, tool)))
        assertEquals(listOf("home", "settings"), ids(result))
    }

    @Test fun pluginZoneCapFiveAndOverflowListed() {
        val many = (1..6).map { i ->
            plugin("com.a.z$i",
                zone = PluginZoneDecl("yz-z$i", "区$i", "plug", i))
        }
        val result = RootBarDynamic.compose(registry(plugins = many))
        assertEquals(7, result.items.size)
        assertEquals(listOf("yz-z6"), result.overflowZoneIds)
        assertEquals(7, RootBarDynamic.MAX_KEYS)
        assertEquals(5, RootBarDynamic.MAX_PLUGIN_ZONES)
        // 停用占位区块后溢出区块补位。
        val after = RootBarDynamic.compose(registry(
            plugins = many.mapIndexed { i, p ->
                if (i == 0) p.copy(enabled = false) else p }))
        assertTrue("yz-z6" in ids(after))
        assertTrue(after.overflowZoneIds.isEmpty())
    }

    @Test fun pluginZoneOrderFollowsRegistryOrder() {
        val b = plugin("com.a.b", zone = PluginZoneDecl("yz-b", "乙区", "plug", 20))
        val a = plugin("com.a.a", zone = PluginZoneDecl("yz-a", "甲区", "plug", 5))
        val result = RootBarDynamic.compose(registry(plugins = listOf(b, a)))
        assertEquals(listOf("home", "yz-a", "yz-b", "settings"), ids(result))
    }

    @Test fun impersonatingHostKeysDroppedButZoneTitlesAllowed() {
        val fakeHome = plugin("com.a.fake1",
            zone = PluginZoneDecl("home", "假主页", "home", 1))
        val fakeTitle = plugin("com.a.fake2",
            zone = PluginZoneDecl("yz-fake", "设置", "settings", 2))
        val center = plugin("com.yingzhou.plugincenter",
            zone = PluginZoneDecl(
                PluginRepositoryRules.CENTER_ZONE_ID, "插件中心", "plug", 3))
        val result = RootBarDynamic.compose(
            registry(plugins = listOf(fakeHome, fakeTitle, center)))
        assertEquals(
            listOf("home", PluginRepositoryRules.CENTER_ZONE_ID, "settings"),
            ids(result))
        assertEquals(ids(result).distinct(), ids(result))
    }

    @Test fun duplicateZoneOrOwnerOnlyOneKey() {
        val first = plugin("com.a.one",
            zone = PluginZoneDecl("yz-dup", "一区", "plug", 1))
        val sameZone = plugin("com.a.two",
            zone = PluginZoneDecl("yz-dup", "二区", "plug", 2))
        val result = RootBarDynamic.compose(
            registry(plugins = listOf(first, sameZone)))
        assertEquals(1, result.items.count { it.id == "yz-dup" })
        assertEquals("com.a.one", result.item("yz-dup")!!.ownerId)
    }

    @Test fun pluginLabelTruncatedIconFallbackPageTitleKept() {
        val long = plugin("com.a.long",
            zone = PluginZoneDecl("yz-long", "超长区块标题啊", "", 1))
        val blank = plugin("com.a.blank",
            zone = PluginZoneDecl("yz-blank", "  ", " ", 2))
        val result = RootBarDynamic.compose(
            registry(plugins = listOf(long, blank)))
        val longItem = result.item("yz-long")!!
        assertEquals("超长区块", longItem.title)
        assertEquals("超长区块标题啊", longItem.pageTitle)
        assertEquals("plug", longItem.icon)
        assertEquals("区块", result.item("yz-blank")!!.title)
    }

    @Test fun resolveSelectedFallsBackHomeWhenZoneGone() {
        val result = RootBarDynamic.compose(registry())
        assertEquals("home", RootBarDynamic.resolveSelected("home", result))
        assertEquals("settings",
            RootBarDynamic.resolveSelected("settings", result))
        // 原生区块页签/动作键都不是根选中位，未装回主页。
        for (gone in listOf("drama", "live", "reading", "music",
            PluginRepositoryRules.CENTER_ZONE_ID))
            assertEquals("home", RootBarDynamic.resolveSelected(gone, result))
    }

    @Test fun minimumNavMatchesEmptyHostSingleSource() {
        val result = RootBarDynamic.compose(registry())
        assertEquals(EmptyHost.MINIMUM_NAV.map { it.id }, ids(result))
        assertEquals(EmptyHost.MINIMUM_NAV.map { it.title },
            result.items.map { it.title })
        assertEquals(2, EmptyHost.MINIMUM_NAV.size)
    }
}
