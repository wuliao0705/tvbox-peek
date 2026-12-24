package dev.yingzhou.app.plugin.modules

import org.junit.Assert.*
import org.junit.Test

// P0-5 路D：海阔混合形态 + v2 清单规则单测。
class HaikuoHybridTest {

    private fun mini(
        permissions: Set<String> = setOf("network", "storage", "playback", "library"),
        domains: List<String> = listOf("*.example.com"),
        engineMin: Int = 2, engineMax: Int = 0,
    ) = HaikuoMiniProgramDescriptor(
        pluginId = "com.example.haikuo.demo", title = "示例小程序",
        mediaKinds = listOf("video"), zoneId = "yz-haikuo-demo",
        zoneTitle = "示例小程序", engineVersionMin = engineMin,
        engineVersionMax = engineMax, permissions = permissions,
        networkDomains = domains)

    @Test fun engineInvisibleAsZone() {
        assertFalse(HaikuoHybridRules.engine.visibleAsZone)
        assertNull(HaikuoHybridRules.engine.zoneId)
        assertFalse(HaikuoHybridRules.engineEntryVisible())
        assertTrue(HaikuoHybridRules.validateEngine(HaikuoHybridRules.engine).isEmpty())
        val bad = HaikuoHybridRules.engine.copy(visibleAsZone = true, zoneId = "hk")
        assertTrue(HaikuoHybridRules.validateEngine(bad).isNotEmpty())
    }

    @Test fun miniHasIndependentEntryAndBottomBar() {
        val m = mini()
        assertTrue(HaikuoHybridRules.validateMini(m).isEmpty())
        assertEquals(listOf("首页", "分类", "收藏", "返回主页"), m.fullBottomTabs)
        assertNotEquals(HaikuoEngineDescriptor.ENGINE_PLUGIN_ID, m.pluginId)
    }

    @Test fun firstMiniInstallGuidesEngineInstall() {
        assertEquals(HaikuoInstallDecision.GUIDE_INSTALL_ENGINE_FIRST,
            HaikuoHybridRules.negotiate(mini(), null, engineEnabled = false))
    }

    @Test fun versionNegotiationOldAndTooNewEngine() {
        assertEquals(HaikuoInstallDecision.UPGRADE_ENGINE_FIRST,
            HaikuoHybridRules.negotiate(mini(engineMin = 3), 2, true))
        assertEquals(HaikuoInstallDecision.MINI_NEEDS_UPDATE_FOR_ENGINE,
            HaikuoHybridRules.negotiate(mini(engineMin = 1, engineMax = 2), 3, true))
        assertEquals(HaikuoInstallDecision.READY,
            HaikuoHybridRules.negotiate(mini(engineMin = 1, engineMax = 3), 2, true))
        assertEquals(HaikuoInstallDecision.ENGINE_DISABLED,
            HaikuoHybridRules.negotiate(mini(), 2, engineEnabled = false))
    }

    @Test fun miniEntryVisibleOnlyWhenEngineReady() {
        val m = mini()
        assertTrue(HaikuoHybridRules.miniEntryVisible(m, true, true, 2, true))
        assertFalse(HaikuoHybridRules.miniEntryVisible(m, true, true, null, false))
        assertFalse(HaikuoHybridRules.miniEntryVisible(m, true, false, 2, true))
        assertFalse(HaikuoHybridRules.miniEntryVisible(m, false, true, 2, true))
    }

    @Test fun dualIsolationPermissionsIntersect() {
        val effective = HaikuoHybridRules.effectivePermissions(
            mini(),
            engineGranted = setOf("network", "storage", "playback"),
            hostAllowed = setOf("network", "playback", "library"))
        // library 引擎没放行、storage 宿主没放行：双隔离后只剩交集。
        assertEquals(setOf("network", "playback"), effective)
    }

    @Test fun networkNeedsBothWhitelists() {
        val m = mini()
        assertTrue(HaikuoHybridRules.networkAllowed(
            m, listOf("*.example.com"), "api.example.com"))
        assertFalse(HaikuoHybridRules.networkAllowed(
            m, listOf("other.com"), "api.example.com"))
        assertFalse(HaikuoHybridRules.networkAllowed(
            m, listOf("*.example.com"), "example.com"))
        assertFalse(HaikuoHybridRules.networkAllowed(
            m, listOf("*.example.com"), "a.b.example.com"))
        val noNetwork = mini(permissions = setOf("storage"), domains = emptyList())
        assertFalse(HaikuoHybridRules.networkAllowed(
            noNetwork, listOf("*.example.com"), "api.example.com"))
    }

    @Test fun storageNamespaceIsolatedPerMini() {
        val ns = HaikuoHybridRules.storageNamespace("com.example.haikuo.demo")
        assertTrue(HaikuoHybridRules.canAccessStorage("com.example.haikuo.demo", ns))
        assertFalse(HaikuoHybridRules.canAccessStorage("com.example.haikuo.other", ns))
        assertFalse(HaikuoHybridRules.canAccessStorage(
            HaikuoEngineDescriptor.ENGINE_PLUGIN_ID, ns))
    }

    @Test fun hostInterfaceMappingCoversFiveSurfaces() {
        val mapping = HaikuoHybridRules.HaikuoHostMapping.entries
        assertEquals(
            listOf("列表", "详情", "搜索", "播放", "收藏"),
            mapping.map { it.haikuoCapability })
        assertEquals("playback",
            HaikuoHybridRules.hostMapping("播放")?.requiredPermission)
        assertEquals("library",
            HaikuoHybridRules.hostMapping("收藏")?.requiredPermission)
        assertTrue(HaikuoHybridRules.hostMapping("搜索")!!
            .hostSurface.contains("search_source"))
    }

    @Test fun unmappedCapabilityExplicitlyRejected() {
        assertNull(HaikuoHybridRules.unsupportedCapabilityError("播放"))
        val err = HaikuoHybridRules.unsupportedCapabilityError("Java加密")
        assertNotNull(err)
        assertTrue(err!!.contains("明确拒绝"))
    }

    @Test fun disableWhileOpenPlanEndsHomeWithNotice() {
        val plan = HaikuoHybridRules.disableMiniPlan()
        assertEquals(HaikuoHybridRules.HaikuoDisableStep.INVALIDATE_SESSION, plan.first())
        assertTrue(plan.indexOf(HaikuoHybridRules.HaikuoDisableStep.CANCEL_REQUESTS) <
            plan.indexOf(HaikuoHybridRules.HaikuoDisableStep.RETURN_HOME))
        assertEquals(HaikuoHybridRules.HaikuoDisableStep.SHOW_NOTICE, plan.last())
        assertTrue(HaikuoHybridRules.disableNotice("示例小程序").contains("已返回主页"))
    }

    @Test fun disableEngineCascadesAndUninstallBlockedByMinis() {
        val minis = listOf(mini())
        assertEquals(listOf("com.example.haikuo.demo"),
            HaikuoHybridRules.disableEngineCascade(minis))
        assertEquals(listOf("com.example.haikuo.demo"),
            HaikuoHybridRules.engineUninstallBlockedBy(minis))
        assertTrue(HaikuoHybridRules.engineUninstallBlockedBy(emptyList()).isEmpty())
    }

    // ---- v2 清单规则 ----

    @Test fun descriptorManifestsPassV2Rules() {
        ModuleSplitCatalog.descriptors.forEach { d ->
            val errors = ModuleManifestV2Rules.validate(
                ModuleManifestV2Rules.fromDescriptor(d))
            assertTrue("${d.title}: $errors", errors.isEmpty())
        }
    }

    @Test fun v2RejectsSchema1AndBadId() {
        val base = ModuleManifestV2Rules.fromDescriptor(
            ModuleSplitCatalog.byModule(BusinessModuleId.LIVE))
        assertTrue(ModuleManifestV2Rules.validate(base.copy(schema = 1))
            .any { it.contains("schema 必须为 2") })
        assertTrue(ModuleManifestV2Rules.validate(base.copy(id = "LivePlugin"))
            .any { it.contains("反向域名") })
    }

    @Test fun v2EngineMustNotDeclareZone() {
        val engineManifest = ModuleManifestV2(
            schema = 2, id = HaikuoEngineDescriptor.ENGINE_PLUGIN_ID,
            name = "海阔引擎", version = "1.0.0", versionCode = 1,
            author = "映舟", type = "haikuo_engine",
            capabilities = setOf("haikuo_runtime"),
            permissions = setOf("network", "storage"))
        assertTrue(ModuleManifestV2Rules.validate(engineManifest).isEmpty())
        assertTrue(ModuleManifestV2Rules.validate(
            engineManifest.copy(zoneId = "haikuo", zoneTitle = "海阔"))
            .any { it.contains("不得声明 zone") })
    }

    @Test fun v2MiniRequiresZoneMediaKindsAndEngineRange() {
        val miniManifest = ModuleManifestV2(
            schema = 2, id = "com.example.haikuo.demo", name = "示例小程序",
            version = "1.0.0", versionCode = 1, author = "示例作者",
            type = "haikuo", mediaKinds = listOf("video"),
            capabilities = setOf("open", "search", "detail", "play"),
            permissions = setOf("network", "storage", "playback", "library"),
            networkDomains = listOf("*.example.com"),
            zoneId = "yz-haikuo-demo", zoneTitle = "示例小程序",
            engineVersionMin = 1)
        assertTrue(ModuleManifestV2Rules.validate(miniManifest).isEmpty())
        assertTrue(ModuleManifestV2Rules.validate(miniManifest.copy(zoneId = null))
            .any { it.contains("zone") })
        assertTrue(ModuleManifestV2Rules.validate(
            miniManifest.copy(mediaKinds = emptyList()))
            .any { it.contains("mediaKinds") })
        assertTrue(ModuleManifestV2Rules.validate(
            miniManifest.copy(engineVersionMin = 0))
            .any { it.contains("引擎最低版本") })
    }

    @Test fun v2RejectsUnknownPermissionAndMediaKind() {
        val base = ModuleManifestV2Rules.fromDescriptor(
            ModuleSplitCatalog.byModule(BusinessModuleId.MUSIC))
        assertTrue(ModuleManifestV2Rules.validate(
            base.copy(permissions = base.permissions + "root"))
            .any { it.contains("未知权限") })
        assertTrue(ModuleManifestV2Rules.validate(
            base.copy(mediaKinds = listOf("hologram")))
            .any { it.contains("未知 mediaKinds") })
    }
}
