package dev.yingzhou.app.plugin.haikuo

import dev.yingzhou.app.plugin.modules.HaikuoMiniProgramDescriptor
import org.junit.Assert.*
import org.junit.Test

// 接线线路E：双隔离闸门单测（清单权限 ∩ 引擎放行 ∩ 宿主允许 + 沙箱面）。
class HaikuoSandboxGateTest {

    private class NoopBridge : HaikuoHostBridge {
        override fun cancelRequests(miniPluginId: String) {}
        override fun saveAllowedState(miniPluginId: String) {}
        override fun revokeRoutes(miniPluginId: String) {}
        override fun returnHome() {}
        override fun showNotice(message: String) {}
        override fun purgeStorage(namespace: String) {}
    }

    private fun mini(
        id: String = "com.example.hk.a", zone: String = "hk-a",
        permissions: Set<String> = setOf("network", "storage", "playback", "library"),
    ) = HaikuoMiniProgramDescriptor(
        pluginId = id, title = "小程序", mediaKinds = listOf("video"),
        zoneId = zone, zoneTitle = "小程序", engineVersionMin = 1,
        permissions = permissions, networkDomains = listOf("*.example.com"))

    private fun setup(
        engineGranted: Set<String> = setOf("network", "storage", "playback", "library"),
        hostAllowed: Set<String> = setOf("network", "storage", "playback", "library"),
        hostDomains: List<String> = listOf("*.example.com"),
        maxCalls: Int = 120,
        clock: () -> Long = { 0L },
    ): Triple<HaikuoRuntime, HaikuoSandboxGate, HaikuoSession> {
        val rt = HaikuoRuntime(NoopBridge()) { 0L }
        rt.registerEngine(1, enabled = true)
        rt.registerMini(mini())
        val gate = HaikuoSandboxGate(rt, engineGranted, hostAllowed, hostDomains,
            maxCallsPerWindow = maxCalls, clockMs = clock)
        val session = (rt.openMini("com.example.hk.a")
            as HaikuoOpenResult.Opened).session
        return Triple(rt, gate, session)
    }

    private fun deniedReason(r: HaikuoGateResult): HaikuoDenyReason {
        assertTrue(r is HaikuoGateResult.Denied)
        return (r as HaikuoGateResult.Denied).reason
    }

    @Test fun mappedCapabilityAllowedWithHostSurface() {
        val (_, gate, s) = setup()
        val r = gate.authorize(HaikuoCallRequest(s, "列表"))
        assertTrue(r is HaikuoGateResult.Allowed)
        assertEquals("宿主原生列表",
            (r as HaikuoGateResult.Allowed).mapping.hostSurface)
    }

    @Test fun unmappedCapabilityExplicitlyDenied() {
        val (_, gate, s) = setup()
        val r = gate.authorize(HaikuoCallRequest(s, "Java加密"))
        assertEquals(HaikuoDenyReason.UNMAPPED_CAPABILITY, deniedReason(r))
        assertTrue((r as HaikuoGateResult.Denied).message.contains("明确拒绝"))
    }

    @Test fun playbackNeedsTripleIntersection() {
        // 宿主关掉 playback：清单+引擎都放行也不行
        val (_, gate, s) = setup(hostAllowed = setOf("network", "storage"))
        assertEquals(HaikuoDenyReason.PERMISSION_NOT_GRANTED,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "播放"))))
        // 引擎不放行 library：收藏被拒，列表仍可
        val (_, gate2, s2) = setup(engineGranted = setOf("network", "storage"))
        assertEquals(HaikuoDenyReason.PERMISSION_NOT_GRANTED,
            deniedReason(gate2.authorize(HaikuoCallRequest(s2, "收藏"))))
        assertTrue(gate2.authorize(HaikuoCallRequest(s2, "列表"))
            is HaikuoGateResult.Allowed)
    }

    @Test fun enginePermissionDoesNotTransferToMini() {
        // 小程序清单没声明 playback，引擎/宿主放行也不借
        val rt = HaikuoRuntime(NoopBridge()) { 0L }
        rt.registerEngine(1, enabled = true)
        rt.registerMini(mini(permissions = setOf("network", "storage")))
        val gate = HaikuoSandboxGate(rt,
            setOf("network", "storage", "playback"),
            setOf("network", "storage", "playback"), listOf("*.example.com"))
        val s = (rt.openMini("com.example.hk.a") as HaikuoOpenResult.Opened).session
        assertEquals(HaikuoDenyReason.PERMISSION_NOT_GRANTED,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "播放"))))
    }

    @Test fun domainDoubleWhitelist() {
        val (_, gate, s) = setup()
        assertTrue(gate.authorize(HaikuoCallRequest(s, "列表",
            domain = "api.example.com")) is HaikuoGateResult.Allowed)
        // 清单外域名
        assertEquals(HaikuoDenyReason.DOMAIN_NOT_ALLOWED,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表",
                domain = "evil.com"))))
        // 通配只一段：a.b.example.com 不命中 *.example.com
        assertEquals(HaikuoDenyReason.DOMAIN_NOT_ALLOWED,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表",
                domain = "a.b.example.com"))))
        // 宿主白名单不放行时清单命中也不行
        val (_, gate2, s2) = setup(hostDomains = listOf("other.com"))
        assertEquals(HaikuoDenyReason.DOMAIN_NOT_ALLOWED,
            deniedReason(gate2.authorize(HaikuoCallRequest(s2, "列表",
                domain = "api.example.com"))))
    }

    @Test fun storageOnlyOwnNamespace() {
        val (_, gate, s) = setup()
        assertTrue(gate.authorize(HaikuoCallRequest(s, "列表",
            storageNamespace = "haikuo:com.example.hk.a"))
            is HaikuoGateResult.Allowed)
        assertEquals(HaikuoDenyReason.STORAGE_FOREIGN,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表",
                storageNamespace = "haikuo:com.example.hk.b"))))
        assertEquals(HaikuoDenyReason.STORAGE_FOREIGN,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表",
                storageNamespace = "haikuo:com.yingzhou.haikuo.engine"))))
    }

    @Test fun deadSessionDeniedAfterDisable() {
        val (rt, gate, s) = setup()
        rt.disableMini("com.example.hk.a")
        assertEquals(HaikuoDenyReason.SESSION_DEAD,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表"))))
    }

    @Test fun payloadCapEnforced() {
        val (_, gate, s) = setup()
        assertEquals(HaikuoDenyReason.PAYLOAD_TOO_LARGE,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表",
                payloadBytes = HaikuoSandboxGate.DEFAULT_MAX_PAYLOAD_BYTES + 1))))
    }

    @Test fun budgetPerMiniIsolatedAndWindowSlides() {
        var now = 0L
        val (rt, gate, s) = setup(maxCalls = 2, clock = { now })
        rt.registerMini(mini("com.example.hk.b", "hk-b"))
        val sb = (rt.openMini("com.example.hk.b") as HaikuoOpenResult.Opened).session
        assertTrue(gate.authorize(HaikuoCallRequest(s, "列表"))
            is HaikuoGateResult.Allowed)
        assertTrue(gate.authorize(HaikuoCallRequest(s, "列表"))
            is HaikuoGateResult.Allowed)
        assertEquals(HaikuoDenyReason.BUDGET_EXCEEDED,
            deniedReason(gate.authorize(HaikuoCallRequest(s, "列表"))))
        // 另一小程序预算独立，不受影响
        assertTrue(gate.authorize(HaikuoCallRequest(sb, "列表"))
            is HaikuoGateResult.Allowed)
        // 窗口滑过后恢复
        now = HaikuoSandboxGate.DEFAULT_WINDOW_MS
        assertTrue(gate.authorize(HaikuoCallRequest(s, "列表"))
            is HaikuoGateResult.Allowed)
    }

    @Test fun scanRuleTextFlagsForbiddenInterfaces() {
        val hits = HaikuoSandboxGate.scanRuleText(
            """{"一级":"js:var x=java:com.foo.Bar; getVar('k')"}""")
        assertEquals(2, hits.size)
        assertTrue(HaikuoSandboxGate.scanRuleText(
            """{"一级":".list&&a@href"}""").isEmpty())
        assertTrue(HaikuoSandboxGate.scanRuleText(
            "Packages.java.lang.Runtime").isNotEmpty())
    }
}
