package dev.yingzhou.app.plugin

import dev.yingzhou.app.ui.NavTabs
import org.junit.Assert.*
import org.junit.Test

// 删插件模式后单测：内置阅读/直播/音乐/导入源原生直达、
// 与主页/设置组成底栏固定六键不可停用隐藏；外来插件区块仍登记
// 同一注册表；区块内底栏统一口径（键数大概一致+返回主页）。
class ZoneModulesTest {
    private fun plugin(
        id: String, enabled: Boolean = true,
        zone: PluginZoneDecl? = null, slots: List<PluginSlotDecl> = emptyList(),
    ) = InstalledPlugin(
        YzPluginManifest(id = id, name = id, version = "1.2.3", author = "映舟",
            type = YzPluginType.FEATURE, capabilities = setOf("open"),
            permissions = setOf("storage"), slots = slots, zone = zone),
        enabled, 0L, "")

    @Test fun builtinZonesRegisteredAsModules() {
        val modules = ZoneModules.builtinModules("0.16.38")
        assertEquals(NavTabs.ALL, modules.map { it.zoneId })
        val zones = modules.filter { it.kind == ZoneModuleKind.BUILTIN }
        assertEquals(listOf("reading", "live", "music", "drama"), zones.map { it.zoneId })
        zones.forEach { decl ->
            // 原生直达固定六键：不可停用摘入口。
            assertFalse(decl.canDisable)
            assertEquals(ZoneModuleForm.NATIVE_BUNDLED, decl.form)
            assertEquals("0.16.38", decl.version)
            assertTrue(decl.permissions.isNotEmpty())
            assertTrue(decl.dataRetainedOnDisable)
            // 内置代码随包：不减包体积，如实标注不冒充真卸载。
            assertFalse(decl.reducesPackageOnRemove)
        }
        // 宿主核心同样不可停用，六键全固定。
        modules.filter { it.kind == ZoneModuleKind.HOST_CORE }
            .forEach { assertFalse(it.canDisable) }
    }

    @Test fun builtinBottomBarsFollowUnifiedSpec() {
        // 优化36：键数大概一致（4-5 含返回主页）、末位统一「返回主页」。
        ZoneModules.builtinModules("0.16.38")
            .filter { it.kind == ZoneModuleKind.BUILTIN }
            .forEach { decl ->
                assertTrue(decl.zoneId, ZoneModules.bottomBarCompliant(decl))
                assertEquals("返回主页",
                    ZoneModules.bottomBarTabs(decl).last().title)
            }
        // 页签与各区块实际底栏一致（防声明与渲染漂移）。
        val byId = ZoneModules.builtinModules("0.16.38").associateBy { it.zoneId }
        assertEquals(listOf("精选", "浏览", "收藏"),
            byId.getValue("drama").bottomTabs.map { it.title })
        assertEquals(listOf("频道", "收藏", "最近", "源管理"),
            byId.getValue("live").bottomTabs.map { it.title })
        assertEquals(listOf("书架", "发现", "书源"),
            byId.getValue("reading").bottomTabs.map { it.title })
        assertEquals(listOf("发现", "榜单", "歌单", "我的"),
            byId.getValue("music").bottomTabs.map { it.title })
    }

    @Test fun storedDisabledBuiltinIgnoredFixedSixKeys() {
        val all = ZoneModules.registry("0.16.38", emptySet(), emptyList())
        assertEquals(NavTabs.ALL, ZoneModules.rootBarKeys(all))
        // 存量 hidden_nav 停用集一律忽略：阅读/直播等原生键不摘、
        // 顺序不漂，与 NavTabs.visible 固定六键口径一致。
        val stored = setOf("reading", "live", "music", "drama")
        val off = ZoneModules.registry("0.16.38", stored, emptyList())
        assertEquals(NavTabs.ALL, ZoneModules.rootBarKeys(off))
        assertEquals(NavTabs.visible(stored), ZoneModules.rootBarKeys(off))
        assertTrue(off.filter { it.decl.kind != ZoneModuleKind.PLUGIN }
            .all { it.enabled })
        // 主页/设置混进停用集同样不生效，六键恒全。
        val coreOff = ZoneModules.registry("0.16.38",
            setOf("home", "settings"), emptyList())
        assertEquals(NavTabs.ALL, ZoneModules.rootBarKeys(coreOff))
    }

    @Test fun pluginZoneJoinsSameRegistry() {
        val reader = plugin("com.demo.reader",
            zone = PluginZoneDecl("yz-reading", "阅读+", "book", 10))
        val tool = plugin("com.demo.tool",
            slots = listOf(PluginSlotDecl("home_card", "工具卡", "plug", 10)))
        val states = ZoneModules.registry("0.16.38", emptySet(), listOf(reader, tool))
        // 无区块/底栏声明的插件不进区块注册表（仍走原插槽）。
        assertEquals(1, states.count { it.decl.kind == ZoneModuleKind.PLUGIN })
        val module = states.first { it.decl.kind == ZoneModuleKind.PLUGIN }
        assertEquals("yz-reading", module.decl.zoneId)
        assertEquals(ZoneModuleForm.DECLARATIVE_SCRIPT, module.decl.form)
        assertEquals("1.2.3", module.decl.version)
        assertTrue(module.decl.reducesPackageOnRemove)
        assertEquals(listOf(module), ZoneModules.pluginBarModules(states))
        // 停用插件区块入口消失；底栏末位仍统一返回主页。
        val off = ZoneModules.registry("0.16.38", emptySet(),
            listOf(reader.copy(enabled = false)))
        assertTrue(ZoneModules.pluginBarModules(off).isEmpty())
        assertEquals("返回主页",
            ZoneModules.bottomBarTabs(module.decl).last().title)
    }

    @Test fun pluginBarLimitAndOrder() {
        val many = (1..6).map {
            plugin("com.demo.z$it",
                zone = PluginZoneDecl("zone-$it", "区块$it", "plug", it))
        }
        val states = ZoneModules.registry("0.16.38", emptySet(), many)
        // 与 PluginSlots bottom_bar 限额 5 同口径（五区块满栏），
        // 超额只在插件仓库可见。
        assertEquals(5, ZoneModules.pluginBarModules(states).size)
        assertEquals(6, states.count { it.decl.kind == ZoneModuleKind.PLUGIN })
        // 插件区块排在内置之后、设置之前。
        val ids = states.map { it.decl.zoneId }
        assertTrue(ids.indexOf("drama") < ids.indexOf("zone-1"))
        assertTrue(ids.indexOf("zone-6") < ids.indexOf("settings"))
    }

    @Test fun bottomBarSlotPluginAlsoModule() {
        val legacy = plugin("com.demo.legacy",
            slots = listOf(PluginSlotDecl("bottom_bar", "旧入口", "plug", 5)))
        val decl = ZoneModules.pluginModule(legacy)
        assertNotNull(decl)
        assertEquals("旧入口", decl!!.title)
        assertEquals("com.demo.legacy", decl.ownerId)
    }
}
