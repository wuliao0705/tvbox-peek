package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// P0-1 最小宿主边界单测：七职责固定、业务域归插件、播放引擎留宿主、
// 插件层位分类（内容源不冒充业务）、越界校验、假插件化判定。
class HostBoundaryTest {
    private fun manifest(
        id: String = "com.a.reader",
        type: YzPluginType? = YzPluginType.FEATURE,
        zone: PluginZoneDecl? = PluginZoneDecl("yz-reading", "阅读"),
        slots: List<PluginSlotDecl> = emptyList(),
        permissions: Set<String> = setOf("network", "storage"),
        entry: String = "main.js",
    ) = YzPluginManifest(id = id, name = "阅读", version = "1.0.0", author = "映舟",
        type = type, capabilities = setOf("open"), zone = zone, slots = slots,
        permissions = permissions, entry = entry)

    private fun installed(m: YzPluginManifest, enabled: Boolean = true) =
        InstalledPlugin(m, enabled, 0L, "")

    @Test fun exactlySevenHostDutiesInOrder() {
        assertEquals(7, HostBoundary.duties.size)
        assertEquals(
            listOf("导航与底栏框架", "插件中心与生命周期", "沙箱运行时",
                "原生渲染与设计系统", "原生播放器内核", "受控存储与网络", "权限与安全"),
            HostBoundary.duties.map { it.label })
        assertTrue(HostBoundary.duties.all { it.retained.isNotEmpty() })
    }

    @Test fun businessDomainsBelongToPlugins() {
        listOf("reading", "live", "music", "shortdrama", "comic", "podcast",
            "interface_sites", "theme", "haikuo").forEach { domain ->
            assertEquals(domain, BoundaryOwner.BUSINESS_PLUGIN, HostBoundary.ownerOf(domain))
        }
        assertEquals(BoundaryOwner.HOST, HostBoundary.ownerOf("navigation"))
        assertEquals(BoundaryOwner.HOST, HostBoundary.ownerOf("playback_kernel"))
        assertNull(HostBoundary.ownerOf("no_such_domain"))
    }

    @Test fun playbackEngineStaysInHostStrategyInPlugin() {
        assertEquals(BoundaryOwner.HOST, HostBoundary.playbackOwner("engine"))
        assertEquals(BoundaryOwner.HOST, HostBoundary.playbackOwner("first_frame"))
        assertEquals(BoundaryOwner.BUSINESS_PLUGIN, HostBoundary.playbackOwner("danmaku"))
        assertEquals(BoundaryOwner.BUSINESS_PLUGIN, HostBoundary.playbackOwner("subtitle"))
        assertEquals(BoundaryOwner.BUSINESS_PLUGIN, HostBoundary.playbackOwner("stream_resolve"))
        assertNull(HostBoundary.playbackOwner("unknown_part"))
    }

    @Test fun layerClassification() {
        // 带 zone 的 feature 是业务层；接口包是内容源层；无区块工具是辅助层。
        assertEquals(PluginLayer.BUSINESS, HostBoundary.layerOf(manifest()))
        assertEquals(PluginLayer.CONTENT_SOURCE, HostBoundary.layerOf(
            manifest(type = YzPluginType.INTERFACE, zone = null)))
        assertEquals(PluginLayer.AUXILIARY, HostBoundary.layerOf(
            manifest(type = YzPluginType.TOOL, zone = null)))
        // bottom_bar 插槽同样带来业务区块。
        assertEquals(PluginLayer.BUSINESS, HostBoundary.layerOf(manifest(
            type = YzPluginType.TOOL, zone = null,
            slots = listOf(PluginSlotDecl("bottom_bar", "工具区")))))
        // 媒体业务类型即使没声明 zone 也是业务层。
        assertEquals(PluginLayer.BUSINESS, HostBoundary.layerOf(
            manifest(type = YzPluginType.LIVE, zone = null)))
    }

    @Test fun contentSourceIsNotBusinessPlugin() {
        // 假插件化二防线：只装数据源不等于装了业务。
        val source = manifest(type = YzPluginType.INTERFACE, zone = null)
        assertFalse(HostBoundary.isBusinessPlugin(source))
        assertTrue(HostBoundary.enabledBusinessPlugins(
            listOf(installed(source))).isEmpty())
    }

    @Test fun enabledBusinessPluginsFiltersDisabled() {
        val on = installed(manifest(id = "com.a.on"))
        val off = installed(manifest(id = "com.a.off"), enabled = false)
        assertEquals(listOf("com.a.on"),
            HostBoundary.enabledBusinessPlugins(listOf(on, off)).map { it.manifest.id })
    }

    @Test fun boundaryViolationsCatchImpersonation() {
        assertTrue(HostBoundary.respectsBoundary(manifest()))
        // 冒名宿主保留面（内置区块与插件中心）。
        assertFalse(HostBoundary.respectsBoundary(
            manifest(zone = PluginZoneDecl("reading", "阅读"))))
        assertFalse(HostBoundary.respectsBoundary(
            manifest(zone = PluginZoneDecl(PluginCenterRules.ZONE_ID, "中心"))))
        // 冒用「返回主页」标题。
        assertFalse(HostBoundary.respectsBoundary(manifest(zone = null,
            slots = listOf(PluginSlotDecl("home_card", ZoneModules.RETURN_HOME_TITLE)))))
        // 未开放权限/插槽。
        assertFalse(HostBoundary.respectsBoundary(
            manifest(permissions = setOf("camera"))))
        assertFalse(HostBoundary.respectsBoundary(manifest(zone = null,
            slots = listOf(PluginSlotDecl("lock_screen", "锁屏")))))
    }

    @Test fun boundaryViolationsCatchNativeCodeAndInterfaceZone() {
        assertFalse(HostBoundary.respectsBoundary(manifest(entry = "engine.so")))
        assertFalse(HostBoundary.respectsBoundary(manifest(entry = "payload.dex")))
        assertFalse(HostBoundary.respectsBoundary(
            manifest(type = YzPluginType.INTERFACE,
                zone = PluginZoneDecl("yz-sites", "站点"))))
    }

    @Test fun fakePluginizationDetection() {
        val reader = installed(manifest())
        // 有阅读区块且对应业务插件已启用：真插件化。
        assertFalse(HostBoundary.isFakePluginization(
            setOf("yz-reading"), listOf(reader)))
        // 没装插件却有业务区块：假插件化一（入口开关）。
        assertTrue(HostBoundary.isFakePluginization(setOf("yz-reading"), emptyList()))
        // 停用后区块还在：同样是假。
        assertTrue(HostBoundary.isFakePluginization(
            setOf("yz-reading"), listOf(installed(manifest(), enabled = false))))
        // 迁移期内置区块显式声明后不误判。
        assertFalse(HostBoundary.isFakePluginization(
            setOf("reading"), emptyList(), builtinBusinessZoneIds = setOf("reading")))
    }
}
