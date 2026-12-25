package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 插件仓库纯逻辑单测：五区块目录、未装/停用/启用状态推导、
// 设置功能区文案。签名无效拒绝在 InstallCoordinator 既有单测。
class PluginRepositoryRulesTest {
    private fun plugin(
        id: String,
        enabled: Boolean = true,
        zoneId: String? = null,
        version: String = "1.0.0",
    ) = InstalledPlugin(
        YzPluginManifest(id = id, name = id, version = version, author = "映舟",
            type = YzPluginType.FEATURE, capabilities = setOf("open"),
            permissions = setOf("storage"),
            zone = zoneId?.let { PluginZoneDecl(it, "区块", "plug", 10) }),
        enabled, 0L, "")

    @Test fun catalogIsFiveZonesInPreviewOrder() {
        assertEquals(listOf("阅读", "音乐", "直播", "导入源", "插件中心"),
            PluginRepositoryRules.INSTALLABLE_ZONES.map { it.title })
        assertEquals(listOf("reading", "music", "live", "drama", "plugin-center"),
            PluginRepositoryRules.INSTALLABLE_ZONES.map { it.key })
        // 规范 zone id 与模块描述符/examples 同源，中心避开保留面。
        assertEquals(
            listOf("yz-reading", "yz-music", "yz-live", "yz-short-drama",
                "yz-plugin-center"),
            PluginRepositoryRules.INSTALLABLE_ZONES.map { it.canonicalZoneId })
        assertEquals(5, PluginRepositoryRules.INSTALLABLE_ZONES
            .map { it.pluginId }.distinct().size)
    }

    @Test fun nothingInstalledAllAbsentFromBottomBar() {
        val statuses = PluginRepositoryRules.statuses(emptyList())
        assertEquals(5, statuses.size)
        assertTrue(statuses.all {
            it.state == InstallableZoneState.NOT_INSTALLED &&
                !it.bottomBarVisible && it.installedPluginId == null })
        assertTrue(PluginRepositoryRules.visibleZoneKeys(emptyList()).isEmpty())
        assertTrue(statuses.all { it.statusLabel.contains("不占底栏") })
    }

    @Test fun enabledShowsDisabledHides() {
        val reader = plugin("com.yingzhou.reader", zoneId = "yz-reading")
        val liveOff = plugin("com.yingzhou.live", enabled = false,
            zoneId = "yz-live")
        val statuses = PluginRepositoryRules.statuses(listOf(reader, liveOff))
            .associateBy { it.zone.key }
        assertEquals(InstallableZoneState.ENABLED,
            statuses.getValue("reading").state)
        assertTrue(statuses.getValue("reading").bottomBarVisible)
        assertEquals(InstallableZoneState.INSTALLED_DISABLED,
            statuses.getValue("live").state)
        assertFalse(statuses.getValue("live").bottomBarVisible)
        assertEquals(listOf("reading"),
            PluginRepositoryRules.visibleZoneKeys(listOf(reader, liveOff)))
    }

    @Test fun matchByOfficialIdAndAliases() {
        // 无 zone 声明但官方 id 命中；导入源别名 yz-drama 也认。
        val music = plugin("com.yingzhou.music")
        val drama = plugin("com.example.drama", zoneId = "yz-drama")
        val center = plugin("com.example.center", zoneId = "plugin-center")
        val statuses = PluginRepositoryRules
            .statuses(listOf(music, drama, center)).associateBy { it.zone.key }
        assertEquals(InstallableZoneState.ENABLED,
            statuses.getValue("music").state)
        assertEquals(InstallableZoneState.ENABLED,
            statuses.getValue("drama").state)
        assertEquals(InstallableZoneState.ENABLED,
            statuses.getValue("plugin-center").state)
        assertTrue(PluginRepositoryRules.isCenterZone("yz-plugin-center"))
        assertTrue(PluginRepositoryRules.isCenterZone("plugin-center"))
        assertFalse(PluginRepositoryRules.isCenterZone("yz-reading"))
    }

    @Test fun enabledWinsOverDisabledDuplicate() {
        val off = plugin("com.a.reader1", enabled = false,
            zoneId = "yz-reading", version = "1.0.0")
        val on = plugin("com.a.reader2", zoneId = "yz-reading",
            version = "2.0.0")
        val status = PluginRepositoryRules.statuses(listOf(off, on))
            .first { it.zone.key == "reading" }
        assertEquals(InstallableZoneState.ENABLED, status.state)
        assertEquals("com.a.reader2", status.installedPluginId)
        assertEquals("2.0.0", status.installedVersion)
    }

    @Test fun unrelatedPluginClaimsNoZone() {
        val tool = plugin("com.a.tool", zoneId = "yz-tool")
        assertNull(PluginRepositoryRules.zoneOf(tool))
        assertTrue(PluginRepositoryRules.visibleZoneKeys(listOf(tool)).isEmpty())
    }

    @Test fun officialZonesDispatchStraightToNativeTab() {
        // 0.16.42 底栏直达：四官方插件 zone+owner 双认，返回
        // RootTab.key，AppNavigation 据此 openZone 进原生页，
        // 不再先落插件页。导入源接 drama（DramaWorkspace）。
        assertEquals("reading", PluginRepositoryRules
            .nativeZoneKey("yz-reading", "com.yingzhou.reader"))
        assertEquals("music", PluginRepositoryRules
            .nativeZoneKey("yz-music", "com.yingzhou.music"))
        assertEquals("live", PluginRepositoryRules
            .nativeZoneKey("yz-live", "com.yingzhou.live"))
        assertEquals("drama", PluginRepositoryRules
            .nativeZoneKey("yz-short-drama", "com.yingzhou.shortdrama"))
        // 导入源别名 yz-drama 同样直达 drama。
        assertEquals("drama", PluginRepositoryRules
            .nativeZoneKey("yz-drama", "com.yingzhou.shortdrama"))
    }

    @Test fun thirdPartyAndCenterNeverDispatchNative() {
        // 第三方冒用官方 zone id：owner 对不上，仍进自己插件页。
        assertNull(PluginRepositoryRules
            .nativeZoneKey("yz-live", "com.example.live"))
        assertNull(PluginRepositoryRules
            .nativeZoneKey("yz-reading", "com.example.reader"))
        // 官方 id 却声明别的 zone：不直达（zone 与 owner 须同区块）。
        assertNull(PluginRepositoryRules
            .nativeZoneKey("yz-music", "com.yingzhou.live"))
        assertNull(PluginRepositoryRules
            .nativeZoneKey("yz-tool", "com.yingzhou.live"))
        // 插件中心走仓库页特例，不混进原生直达。
        assertNull(PluginRepositoryRules.nativeZoneKey(
            "yz-plugin-center", "com.yingzhou.plugincenter"))
        assertNull(PluginRepositoryRules.nativeZoneKey("", ""))
    }

    @Test fun sectionStatusReportsRealCounts() {
        assertEquals("已安装 · 可安装 · 导入文件/链接",
            PluginRepositoryRules.sectionStatus(null, 0))
        assertEquals("还没有插件 · 5 个区块可安装",
            PluginRepositoryRules.sectionStatus(0, 0))
        assertEquals("已装 3 个 · 启用 2 个 · 5 个区块可安装",
            PluginRepositoryRules.sectionStatus(3, 2))
        assertEquals("插件仓库", PluginRepositoryRules.SECTION_TITLE)
        assertTrue(PluginRepositoryRules.SECTION_DESCRIPTION
            .contains("签名无效"))
    }
}
