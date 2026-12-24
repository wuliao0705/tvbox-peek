package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 空宿主根底栏动态化单测：主页/插件中心/设置恒在，装插件才出
// 区块、停用消失，迁移期内置区块同口径，总键封顶与溢出如实列出。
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
        // 注册表加载中/失败兜底：永不空栏、永不锁死。
        val result = RootBarDynamic.compose(emptyList())
        assertEquals(listOf("home", "plugin-center", "settings"), ids(result))
        assertEquals(listOf("主页", "插件中心", "设置"),
            result.items.map { it.title })
        assertTrue(result.isEmptyHostBar)
        assertTrue(result.overflowZoneIds.isEmpty())
    }

    @Test fun allBuiltinDisabledIsEmptyHostBar() {
        val result = RootBarDynamic.compose(
            registry(disabledBuiltin = setOf("drama", "live", "reading", "music")))
        assertEquals(listOf("home", "plugin-center", "settings"), ids(result))
        assertTrue(result.isEmptyHostBar)
    }

    @Test fun enabledBuiltinZonesAppearInOrderSettingsLast() {
        val result = RootBarDynamic.compose(registry())
        assertEquals(
            listOf("home", "plugin-center", "drama", "live", "reading", "music", "settings"),
            ids(result))
        assertFalse(result.isEmptyHostBar)
        assertEquals(RootBarDynamic.Kind.HOST_PLUGIN_CENTER,
            result.items[1].kind)
        assertTrue(result.items[1].isAction)
        assertEquals(RootBarDynamic.Kind.BUILTIN_ZONE,
            result.item("live")!!.kind)
        assertEquals("settings", result.items.last().id)
        assertTrue(result.overflowZoneIds.isEmpty())
    }

    @Test fun disabledBuiltinZoneDisappearsReenableRestores() {
        val off = RootBarDynamic.compose(
            registry(disabledBuiltin = setOf("live", "music")))
        assertEquals(
            listOf("home", "plugin-center", "drama", "reading", "settings"), ids(off))
        val on = RootBarDynamic.compose(registry())
        assertTrue("live" in ids(on) && "music" in ids(on))
    }

    @Test fun installedEnabledPluginZoneAppearsBeforeSettings() {
        val reader = plugin("com.a.reader",
            zone = PluginZoneDecl("yz-reading", "阅读+", "book", 10))
        val result = RootBarDynamic.compose(
            registry(disabledBuiltin = setOf("drama", "live", "reading", "music"),
                plugins = listOf(reader)))
        assertEquals(listOf("home", "plugin-center", "yz-reading", "settings"),
            ids(result))
        val item = result.item("yz-reading")!!
        assertEquals(RootBarDynamic.Kind.PLUGIN_ZONE, item.kind)
        assertEquals("com.a.reader", item.ownerId)
        assertTrue(item.isAction)
        assertFalse(result.isEmptyHostBar)
    }

    @Test fun disabledOrUninstalledPluginZoneDisappears() {
        val reader = plugin("com.a.reader",
            zone = PluginZoneDecl("yz-reading", "阅读+", "book", 10))
        val allOff = setOf("drama", "live", "reading", "music")
        val disabled = RootBarDynamic.compose(registry(allOff,
            listOf(reader.copy(enabled = false))))
        assertEquals(listOf("home", "plugin-center", "settings"), ids(disabled))
        assertTrue(disabled.isEmptyHostBar)
        // 卸载（不在注册表）同样消失；再启用装回。
        val uninstalled = RootBarDynamic.compose(registry(allOff, emptyList()))
        assertTrue("yz-reading" !in ids(uninstalled))
        val reenabled = RootBarDynamic.compose(registry(allOff, listOf(reader)))
        assertTrue("yz-reading" in ids(reenabled))
    }

    @Test fun pluginWithoutZoneDoesNotAddRootKey() {
        // 接口包/工具插件不声明区块：装上也不占根栏（走站点/插槽）。
        val sites = plugin("com.a.sites", type = YzPluginType.INTERFACE)
        val tool = plugin("com.a.tool",
            slots = listOf(PluginSlotDecl("home_card", "工具卡")))
        val result = RootBarDynamic.compose(registry(
            disabledBuiltin = setOf("drama", "live", "reading", "music"),
            plugins = listOf(sites, tool)))
        assertEquals(listOf("home", "plugin-center", "settings"), ids(result))
        assertTrue(result.isEmptyHostBar)
    }

    @Test fun pluginZonePriorityDisplacesLastBuiltinToOverflow() {
        // 全内置启用 + 装 1 插件区块：总键封顶 7，插件必须当场可见，
        // 末位内置 music 挤到溢出（如实列出）；停用插件后 music 补回。
        val extra = plugin("com.a.extra",
            zone = PluginZoneDecl("yz-extra", "新区块", "plug", 10))
        val result = RootBarDynamic.compose(registry(plugins = listOf(extra)))
        assertEquals(7, result.items.size)
        assertEquals(
            listOf("home", "plugin-center", "drama", "live", "reading",
                "yz-extra", "settings"), ids(result))
        assertEquals(listOf("music"), result.overflowZoneIds)
        val afterDisable = RootBarDynamic.compose(
            registry(plugins = listOf(extra.copy(enabled = false))))
        assertTrue("music" in ids(afterDisable))
        assertTrue(afterDisable.overflowZoneIds.isEmpty())
    }

    @Test fun pluginZoneCapTwoAndTotalCapSeven() {
        val many = (1..3).map { i ->
            plugin("com.a.z$i",
                zone = PluginZoneDecl("yz-z$i", "区$i", "plug", i))
        }
        val result = RootBarDynamic.compose(registry(
            disabledBuiltin = setOf("drama", "live", "reading", "music"),
            plugins = many))
        // bottom_bar 限额 2：第 3 个进溢出，不挤爆底栏。
        assertEquals(listOf("home", "plugin-center", "yz-z1", "yz-z2", "settings"),
            ids(result))
        assertEquals(listOf("yz-z3"), result.overflowZoneIds)
        assertTrue(result.items.size <= RootBarDynamic.MAX_KEYS)
        assertEquals(7, RootBarDynamic.MAX_KEYS)
        assertEquals(2, RootBarDynamic.MAX_PLUGIN_ZONES)
    }

    @Test fun pluginZoneOrderFollowsDeclOrder() {
        val b = plugin("com.a.b", zone = PluginZoneDecl("yz-b", "乙区", "plug", 20))
        val a = plugin("com.a.a", zone = PluginZoneDecl("yz-a", "甲区", "plug", 5))
        val result = RootBarDynamic.compose(registry(
            disabledBuiltin = setOf("drama", "live", "reading", "music"),
            plugins = listOf(b, a)))
        assertEquals(listOf("home", "plugin-center", "yz-a", "yz-b", "settings"),
            ids(result))
    }

    @Test fun impersonatingPluginZonesDropped() {
        val fakeHome = plugin("com.a.fake1",
            zone = PluginZoneDecl("home", "假主页", "home", 1))
        val fakeCenter = plugin("com.a.fake2",
            zone = PluginZoneDecl("plugin-center", "假中心", "plug", 2))
        val fakeTitle = plugin("com.a.fake3",
            zone = PluginZoneDecl("yz-fake", "设置", "settings", 3))
        val result = RootBarDynamic.compose(registry(
            disabledBuiltin = setOf("drama", "live", "reading", "music"),
            plugins = listOf(fakeHome, fakeCenter, fakeTitle)))
        assertEquals(listOf("home", "plugin-center", "settings"), ids(result))
        // 宿主键只出现一次。
        assertEquals(ids(result).distinct(), ids(result))
    }

    @Test fun duplicateZoneOrOwnerOnlyOneKey() {
        val first = plugin("com.a.one",
            zone = PluginZoneDecl("yz-dup", "一区", "plug", 1))
        val sameZone = plugin("com.a.two",
            zone = PluginZoneDecl("yz-dup", "二区", "plug", 2))
        val result = RootBarDynamic.compose(registry(
            disabledBuiltin = setOf("drama", "live", "reading", "music"),
            plugins = listOf(first, sameZone)))
        assertEquals(1, result.items.count { it.id == "yz-dup" })
        assertEquals("com.a.one", result.item("yz-dup")!!.ownerId)
    }

    @Test fun pluginLabelTruncatedIconFallbackPageTitleKept() {
        val long = plugin("com.a.long",
            zone = PluginZoneDecl("yz-long", "超长区块标题啊", "", 1))
        val blank = plugin("com.a.blank",
            zone = PluginZoneDecl("yz-blank", "  ", " ", 2))
        val result = RootBarDynamic.compose(registry(
            disabledBuiltin = setOf("drama", "live", "reading", "music"),
            plugins = listOf(long, blank)))
        val longItem = result.item("yz-long")!!
        assertEquals("超长区块", longItem.title)
        assertEquals("超长区块标题啊", longItem.pageTitle)
        assertEquals("plug", longItem.icon)
        assertEquals("区块", result.item("yz-blank")!!.title)
    }

    @Test fun resolveSelectedFallsBackHomeWhenZoneGone() {
        val withLive = RootBarDynamic.compose(registry())
        assertEquals("live", RootBarDynamic.resolveSelected("live", withLive))
        assertEquals("settings",
            RootBarDynamic.resolveSelected("settings", withLive))
        val withoutLive = RootBarDynamic.compose(
            registry(disabledBuiltin = setOf("live")))
        assertEquals("home",
            RootBarDynamic.resolveSelected("live", withoutLive))
        // 动作键不是根页签选中位。
        assertEquals("home",
            RootBarDynamic.resolveSelected("plugin-center", withLive))
        assertEquals(listOf("home", "drama", "live", "reading", "music", "settings"),
            withLive.selectableIds)
    }

    @Test fun minimumNavMatchesEmptyHostSingleSource() {
        val result = RootBarDynamic.compose(registry())
        val minIds = EmptyHost.MINIMUM_NAV.map { it.id }
        assertEquals(minIds[0], result.items.first().id)
        assertEquals(minIds[1], result.items[1].id)
        assertEquals(minIds[2], result.items.last().id)
        assertEquals(EmptyHost.MINIMUM_NAV.map { it.title },
            listOf(result.items.first().title, result.items[1].title,
                result.items.last().title))
    }
}
