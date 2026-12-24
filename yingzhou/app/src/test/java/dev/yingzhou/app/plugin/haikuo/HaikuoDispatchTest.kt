package dev.yingzhou.app.plugin.haikuo

import dev.yingzhou.app.plugin.InstalledPlugin
import dev.yingzhou.app.plugin.PluginSlotEntry
import dev.yingzhou.app.plugin.PluginZoneDecl
import dev.yingzhou.app.plugin.YzPluginManifest
import dev.yingzhou.app.plugin.modules.HaikuoEngineDescriptor
import dev.yingzhou.app.plugin.modules.HaikuoMiniProgramDescriptor
import org.junit.Assert.*
import org.junit.Test

// 接线线路E：调度（闸门先行）+ 宿主适配（识别/同步/引擎剔除）单测。
class HaikuoDispatchTest {

    private class NoopBridge : HaikuoHostBridge {
        override fun cancelRequests(miniPluginId: String) {}
        override fun saveAllowedState(miniPluginId: String) {}
        override fun revokeRoutes(miniPluginId: String) {}
        override fun returnHome() {}
        override fun showNotice(message: String) {}
        override fun purgeStorage(namespace: String) {}
    }

    private fun mini() = HaikuoMiniProgramDescriptor(
        pluginId = "com.example.hk.a", title = "小程序A",
        mediaKinds = listOf("video"), zoneId = "hk-a", zoneTitle = "小程序A",
        engineVersionMin = 1,
        permissions = setOf("network", "storage", "playback", "library"),
        networkDomains = listOf("*.example.com"))

    private fun setup(
        executor: HaikuoRuleExecutor,
    ): Triple<HaikuoRuntime, HaikuoDispatcher, HaikuoSession> {
        val rt = HaikuoRuntime(NoopBridge()) { 0L }
        rt.registerEngine(1, enabled = true)
        rt.registerMini(mini())
        val perms = setOf("network", "storage", "playback", "library")
        val gate = HaikuoSandboxGate(rt, perms, perms, listOf("*.example.com"))
        val session = (rt.openMini("com.example.hk.a")
            as HaikuoOpenResult.Opened).session
        return Triple(rt, HaikuoDispatcher(rt, gate, executor), session)
    }

    @Test fun dispatchMapsToHostSurface() {
        val (_, dispatcher, s) = setup { _, cap, _ -> """{"cap":"$cap"}""" }
        val r = dispatcher.dispatch(s, "播放")
        assertTrue(r is HaikuoDispatchResult.Success)
        assertEquals("宿主原生播放器", (r as HaikuoDispatchResult.Success).hostSurface)
        val search = dispatcher.dispatch(s, "搜索")
        assertEquals("宿主搜索源插槽 search_source",
            (search as HaikuoDispatchResult.Success).hostSurface)
    }

    @Test fun gateDenialNeverCallsExecutor() {
        var calls = 0
        val (_, dispatcher, s) = setup { _, _, _ -> calls++; "{}" }
        val r = dispatcher.dispatch(s, "列表", domain = "evil.com")
        assertTrue(r is HaikuoDispatchResult.Denied)
        assertEquals(HaikuoDenyReason.DOMAIN_NOT_ALLOWED,
            (r as HaikuoDispatchResult.Denied).reason)
        assertEquals(0, calls)
    }

    @Test fun executorFailureExplicitNotBlank() {
        val (_, dispatcher, s) = setup { _, _, _ -> error("规则解析失败") }
        val r = dispatcher.dispatch(s, "详情")
        assertTrue(r is HaikuoDispatchResult.ExecutorFailed)
        assertTrue((r as HaikuoDispatchResult.ExecutorFailed).message
            .contains("规则解析失败"))
    }

    @Test fun oversizedOutputDiscarded() {
        val (_, dispatcher, s) = setup { _, _, _ -> "x".repeat(2_000_000) }
        assertTrue(dispatcher.dispatch(s, "列表")
            is HaikuoDispatchResult.ExecutorFailed)
    }

    @Test fun disabledDuringExecutionDiscardsResult() {
        lateinit var rtRef: HaikuoRuntime
        val (rt, dispatcher, s) = setup { _, _, _ ->
            rtRef.disableMini("com.example.hk.a"); "{}"
        }
        rtRef = rt
        val r = dispatcher.dispatch(s, "列表")
        assertTrue(r is HaikuoDispatchResult.Denied)
        assertEquals(HaikuoDenyReason.SESSION_DEAD,
            (r as HaikuoDispatchResult.Denied).reason)
    }

    // ---------- 宿主适配 ----------

    private fun installed(
        id: String, entry: String = "main.js",
        capabilities: Set<String> = emptySet(),
        zone: PluginZoneDecl? = null, versionCode: Int = 1,
        enabled: Boolean = true,
    ) = InstalledPlugin(
        manifest = YzPluginManifest(
            id = id, name = id, version = "1.0.0", versionCode = versionCode,
            entry = entry, capabilities = capabilities,
            permissions = setOf("network", "storage", "playback"),
            networkDomains = listOf("*.example.com"), zone = zone),
        enabled = enabled, installedAt = 0L, scriptSha256 = "")

    @Test fun adapterRecognizesEngineAndMiniOnly() {
        val engine = installed(HaikuoEngineDescriptor.ENGINE_PLUGIN_ID,
            capabilities = setOf("haikuo_runtime"))
        val miniP = installed("com.example.hk.a", entry = "rule.json",
            zone = PluginZoneDecl("hk-a", "小程序A", "grid", 60))
        val normal = installed("com.example.normal",
            zone = PluginZoneDecl("normal", "普通", "plug", 50))
        assertTrue(HaikuoHostAdapter.isEngine(engine))
        assertFalse(HaikuoHostAdapter.isMini(engine))
        assertTrue(HaikuoHostAdapter.isMini(miniP))
        assertFalse(HaikuoHostAdapter.isEngine(miniP))
        assertFalse(HaikuoHostAdapter.isMini(normal))
        // 同 id 但无 haikuo_runtime 能力：不认作引擎
        assertFalse(HaikuoHostAdapter.isEngine(
            installed(HaikuoEngineDescriptor.ENGINE_PLUGIN_ID)))
    }

    @Test fun syncFromInstalledRegistersEngineAndMinisIndependently() {
        val rt = HaikuoRuntime(NoopBridge()) { 0L }
        val plugins = listOf(
            installed(HaikuoEngineDescriptor.ENGINE_PLUGIN_ID,
                capabilities = setOf("haikuo_runtime"), versionCode = 2),
            installed("com.example.hk.a", entry = "rule.json",
                zone = PluginZoneDecl("hk-a", "小程序A", "grid", 60)),
            installed("com.example.hk.b", entry = "rule.json",
                zone = PluginZoneDecl("hk-b", "小程序B", "grid", 61),
                enabled = false),
            installed("com.example.normal"))
        val errors = HaikuoHostAdapter.syncFromInstalled(rt, plugins)
        assertTrue(errors.toString(), errors.isEmpty())
        assertTrue(rt.isEngineInstalled)
        assertEquals(listOf("com.example.hk.a"), 
            rt.visibleEntries().map { it.miniPluginId })
        assertEquals(3, rt.managementEntries().size)
    }

    @Test fun syncWithoutEngineKeepsMinisPendingGuide() {
        val rt = HaikuoRuntime(NoopBridge()) { 0L }
        val errors = HaikuoHostAdapter.syncFromInstalled(rt, listOf(
            installed("com.example.hk.a", entry = "rule.json",
                zone = PluginZoneDecl("hk-a", "小程序A", "grid", 60))))
        assertTrue(errors.isEmpty())
        assertTrue(rt.visibleEntries().isEmpty())
        assertTrue(rt.openMini("com.example.hk.a")
            is HaikuoOpenResult.GuideInstallEngine)
    }

    @Test fun syncRepeatableWithoutKillingSessions() {
        val rt = HaikuoRuntime(NoopBridge()) { 0L }
        val plugins = listOf(
            installed(HaikuoEngineDescriptor.ENGINE_PLUGIN_ID,
                capabilities = setOf("haikuo_runtime"), versionCode = 2),
            installed("com.example.hk.a", entry = "rule.json",
                zone = PluginZoneDecl("hk-a", "小程序A", "grid", 60)))
        assertTrue(HaikuoHostAdapter.syncFromInstalled(rt, plugins).isEmpty())
        val s = (rt.openMini("com.example.hk.a") as HaikuoOpenResult.Opened).session
        assertTrue(HaikuoHostAdapter.syncFromInstalled(rt, plugins).isEmpty())
        assertTrue(rt.isSessionLive(s))
        // 同步到停用态：入口消失、会话失效
        val disabled = listOf(plugins[0], plugins[1].copy(enabled = false))
        assertTrue(HaikuoHostAdapter.syncFromInstalled(rt, disabled).isEmpty())
        assertFalse(rt.isSessionLive(s))
        assertTrue(rt.visibleEntries().isEmpty())
    }

    @Test fun stripEngineFromAllSlots() {
        val engineEntry = PluginSlotEntry(
            HaikuoEngineDescriptor.ENGINE_PLUGIN_ID, "海阔引擎",
            "bottom_bar", "海阔引擎", "plug", 10)
        val miniEntry = PluginSlotEntry(
            "com.example.hk.a", "小程序A", "bottom_bar", "小程序A", "grid", 60)
        val stripped = HaikuoHostAdapter.stripEngineFromSlots(mapOf(
            "bottom_bar" to listOf(engineEntry, miniEntry),
            "search_source" to listOf(engineEntry.copy(slot = "search_source"))))
        assertEquals(listOf(miniEntry), stripped["bottom_bar"])
        assertTrue(stripped["search_source"]!!.isEmpty())
    }
}
