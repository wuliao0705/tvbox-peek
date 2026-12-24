package dev.yingzhou.app.plugin.haikuo

import dev.yingzhou.app.plugin.modules.HaikuoEngineDescriptor
import dev.yingzhou.app.plugin.modules.HaikuoHybridRules
import dev.yingzhou.app.plugin.modules.HaikuoInstallDecision
import dev.yingzhou.app.plugin.modules.HaikuoMiniProgramDescriptor
import org.junit.Assert.*
import org.junit.Test

// 接线线路E：海阔运行时状态机单测（混合形态/引擎不可见/小程序独立）。
class HaikuoRuntimeTest {

    private class FakeBridge : HaikuoHostBridge {
        val events = mutableListOf<String>()
        override fun cancelRequests(miniPluginId: String) { events += "cancel:$miniPluginId" }
        override fun saveAllowedState(miniPluginId: String) { events += "save:$miniPluginId" }
        override fun revokeRoutes(miniPluginId: String) { events += "revoke:$miniPluginId" }
        override fun returnHome() { events += "home" }
        override fun showNotice(message: String) { events += "notice:$message" }
        override fun purgeStorage(namespace: String) { events += "purge:$namespace" }
    }

    private fun mini(
        id: String = "com.example.hk.a", zone: String = "hk-a",
        title: String = "小程序A", order: Int = 60,
        engineMin: Int = 1, engineMax: Int = 0,
    ) = HaikuoMiniProgramDescriptor(
        pluginId = id, title = title, mediaKinds = listOf("video"),
        zoneId = zone, zoneTitle = title, zoneOrder = order,
        engineVersionMin = engineMin, engineVersionMax = engineMax,
        permissions = setOf("network", "storage", "playback", "library"),
        networkDomains = listOf("*.example.com"))

    private fun runtimeWithEngine(bridge: FakeBridge = FakeBridge()): HaikuoRuntime {
        val rt = HaikuoRuntime(bridge) { 1_000L }
        assertTrue(rt.registerEngine(2, enabled = true).isEmpty())
        return rt
    }

    @Test fun engineNeverVisibleAsEntryButInManagement() {
        val rt = runtimeWithEngine()
        assertTrue(rt.registerMini(mini()).isEmpty())
        val visible = rt.visibleEntries()
        assertEquals(listOf("com.example.hk.a"), visible.map { it.miniPluginId })
        assertTrue(visible.none {
            it.miniPluginId == HaikuoEngineDescriptor.ENGINE_PLUGIN_ID })
        val mgmt = rt.managementEntries()
        assertEquals(2, mgmt.size)
        assertTrue(mgmt.first().isEngine)
        assertEquals(HaikuoInstallDecision.READY, mgmt.last().decision)
    }

    @Test fun engineCannotBeOpenedAsMini() {
        val rt = runtimeWithEngine()
        val r = rt.openMini(HaikuoEngineDescriptor.ENGINE_PLUGIN_ID)
        assertTrue(r is HaikuoOpenResult.Blocked)
        assertEquals(0, rt.liveSessionCount())
    }

    @Test fun engineDeclaringZoneRejected() {
        val rt = HaikuoRuntime(FakeBridge())
        val bad = HaikuoHybridRules.engine.copy(visibleAsZone = true, zoneId = "hk")
        assertTrue(rt.registerEngine(1, true, bad).isNotEmpty())
        assertFalse(rt.isEngineInstalled)
    }

    @Test fun firstMiniWithoutEngineGuidesAndResumes() {
        val rt = HaikuoRuntime(FakeBridge()) { 5L }
        assertTrue(rt.registerMini(mini()).isEmpty())
        assertTrue(rt.visibleEntries().isEmpty())
        val r = rt.openMini("com.example.hk.a")
        assertTrue(r is HaikuoOpenResult.GuideInstallEngine)
        assertEquals("com.example.hk.a", rt.pendingOpen)
        assertTrue(rt.registerEngine(1, enabled = true).isEmpty())
        val resumed = rt.resumePendingOpen()
        assertTrue(resumed is HaikuoOpenResult.Opened)
        assertNull(rt.pendingOpen)
        assertEquals(1, rt.visibleEntries().size)
    }

    @Test fun versionNegotiationBlocksOpen() {
        val rt = runtimeWithEngine()
        assertTrue(rt.registerMini(mini(engineMin = 3)).isEmpty())
        val old = rt.openMini("com.example.hk.a")
        assertTrue(old is HaikuoOpenResult.Blocked)
        assertEquals(HaikuoInstallDecision.UPGRADE_ENGINE_FIRST,
            (old as HaikuoOpenResult.Blocked).decision)
        assertTrue(rt.visibleEntries().isEmpty())
    }

    @Test fun miniTooOldForNewEngineBlocked() {
        val rt = runtimeWithEngine()
        assertTrue(rt.registerMini(mini(engineMin = 1, engineMax = 1)).isEmpty())
        val r = rt.openMini("com.example.hk.a")
        assertEquals(HaikuoInstallDecision.MINI_NEEDS_UPDATE_FOR_ENGINE,
            (r as HaikuoOpenResult.Blocked).decision)
    }

    @Test fun minisIndependentDisableOnlyAffectsSelf() {
        val bridge = FakeBridge()
        val rt = runtimeWithEngine(bridge)
        rt.registerMini(mini())
        rt.registerMini(mini("com.example.hk.b", "hk-b", "小程序B", order = 61))
        val sa = (rt.openMini("com.example.hk.a") as HaikuoOpenResult.Opened).session
        val sb = (rt.openMini("com.example.hk.b") as HaikuoOpenResult.Opened).session
        assertTrue(rt.disableMini("com.example.hk.a"))
        assertFalse(rt.isSessionLive(sa))
        assertTrue(rt.isSessionLive(sb))
        assertEquals(listOf("com.example.hk.b"),
            rt.visibleEntries().map { it.miniPluginId })
        // 六步顺序：cancel→save→revoke→home→notice（失效会话无桥事件）
        val idx = listOf("cancel:com.example.hk.a", "save:com.example.hk.a",
            "revoke:com.example.hk.a", "home").map { bridge.events.indexOf(it) }
        assertTrue(idx.zipWithNext().all { (x, y) -> x in 0 until y })
        assertTrue(bridge.events.last().startsWith("notice:"))
        // 再启用入口恢复，旧会话不复活
        assertTrue(rt.enableMini("com.example.hk.a"))
        assertEquals(2, rt.visibleEntries().size)
        assertFalse(rt.isSessionLive(sa))
    }

    @Test fun disableEngineCascadesButKeepsDataAndReenableRestores() {
        val bridge = FakeBridge()
        val rt = runtimeWithEngine(bridge)
        rt.registerMini(mini())
        rt.registerMini(mini("com.example.hk.b", "hk-b", "小程序B", order = 61))
        val sa = (rt.openMini("com.example.hk.a") as HaikuoOpenResult.Opened).session
        val affected = rt.disableEngine()
        assertEquals(setOf("com.example.hk.a", "com.example.hk.b"), affected.toSet())
        assertTrue(rt.visibleEntries().isEmpty())
        assertFalse(rt.isSessionLive(sa))
        assertEquals(2, rt.installedMiniIds.size)
        assertEquals(1, bridge.events.count { it == "home" })
        val blocked = rt.openMini("com.example.hk.a")
        assertEquals(HaikuoInstallDecision.ENGINE_DISABLED,
            (blocked as HaikuoOpenResult.Blocked).decision)
        assertTrue(rt.enableEngine())
        assertEquals(2, rt.visibleEntries().size)
        assertFalse(rt.isSessionLive(sa))
        assertTrue(rt.openMini("com.example.hk.a") is HaikuoOpenResult.Opened)
    }

    @Test fun uninstallEngineBlockedByMinisThenRemoved() {
        val rt = runtimeWithEngine()
        rt.registerMini(mini())
        val blocked = rt.uninstallEngine()
        assertTrue(blocked is HaikuoEngineUninstallResult.BlockedByMinis)
        assertEquals(listOf("com.example.hk.a"),
            (blocked as HaikuoEngineUninstallResult.BlockedByMinis).miniPluginIds)
        assertTrue(rt.isEngineInstalled)
        assertTrue(rt.uninstallMini("com.example.hk.a"))
        assertEquals(HaikuoEngineUninstallResult.Removed, rt.uninstallEngine())
        assertEquals(HaikuoEngineUninstallResult.NotInstalled, rt.uninstallEngine())
    }

    @Test fun uninstallMiniPurgesOnlyOwnStorage() {
        val bridge = FakeBridge()
        val rt = runtimeWithEngine(bridge)
        rt.registerMini(mini())
        rt.registerMini(mini("com.example.hk.b", "hk-b", "小程序B", order = 61))
        val sb = (rt.openMini("com.example.hk.b") as HaikuoOpenResult.Opened).session
        assertTrue(rt.uninstallMini("com.example.hk.a"))
        assertEquals(listOf("purge:haikuo:com.example.hk.a"),
            bridge.events.filter { it.startsWith("purge:") })
        assertTrue(rt.isSessionLive(sb))
        assertEquals(listOf("com.example.hk.b"), rt.installedMiniIds)
    }

    @Test fun duplicateIdAndZoneRejected() {
        val rt = runtimeWithEngine()
        assertTrue(rt.registerMini(mini()).isEmpty())
        assertTrue(rt.registerMini(mini()).isNotEmpty())
        assertTrue(rt.registerMini(
            mini("com.example.hk.b", "hk-a", "小程序B")).isNotEmpty())
        assertEquals(1, rt.installedMiniIds.size)
    }

    @Test fun updateMiniInvalidatesOnlyOwnSessions() {
        val rt = runtimeWithEngine()
        rt.registerMini(mini())
        rt.registerMini(mini("com.example.hk.b", "hk-b", "小程序B", order = 61))
        val sa = (rt.openMini("com.example.hk.a") as HaikuoOpenResult.Opened).session
        val sb = (rt.openMini("com.example.hk.b") as HaikuoOpenResult.Opened).session
        assertTrue(rt.updateMini(mini(title = "小程序A2")).isEmpty())
        assertFalse(rt.isSessionLive(sa))
        assertTrue(rt.isSessionLive(sb))
        assertEquals("小程序A2", rt.descriptorOf("com.example.hk.a")?.title)
    }

    @Test fun engineUpdateInvalidatesAllSessionsAndRenegotiates() {
        val rt = runtimeWithEngine()
        rt.registerMini(mini(engineMin = 1, engineMax = 2))
        val sa = (rt.openMini("com.example.hk.a") as HaikuoOpenResult.Opened).session
        assertTrue(rt.registerEngine(3, enabled = true).isEmpty())
        assertFalse(rt.isSessionLive(sa))
        assertTrue(rt.visibleEntries().isEmpty())
        assertEquals(HaikuoInstallDecision.MINI_NEEDS_UPDATE_FOR_ENGINE,
            rt.decisionOf("com.example.hk.a"))
    }

    @Test fun openUnknownAndDisabledMini() {
        val rt = runtimeWithEngine()
        assertTrue(rt.openMini("com.example.nope") is HaikuoOpenResult.NotFound)
        rt.registerMini(mini(), enabled = false)
        assertTrue(rt.openMini("com.example.hk.a") is HaikuoOpenResult.MiniDisabled)
        assertTrue(rt.visibleEntries().isEmpty())
    }

    @Test fun visibleEntriesSortedAndBottomBarHasReturnHome() {
        val rt = runtimeWithEngine()
        rt.registerMini(mini("com.example.hk.b", "hk-b", "小程序B", order = 61))
        rt.registerMini(mini(order = 59))
        val visible = rt.visibleEntries()
        assertEquals(listOf("com.example.hk.a", "com.example.hk.b"),
            visible.map { it.miniPluginId })
        assertEquals("返回主页", visible.first().bottomTabs.last())
    }
}
