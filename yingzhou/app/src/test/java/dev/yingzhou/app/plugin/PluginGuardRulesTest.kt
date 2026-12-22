package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// 优化28：插件守卫规则单测（未本地运行，随打包跑全量）。
class PluginGuardRulesTest {
    private fun manifest(signature: String) = YzPluginManifest(
        id = "com.demo.x", name = "x", version = "1.0.0", author = "映舟",
        type = YzPluginType.FEATURE, capabilities = setOf("open"), signature = signature)

    @Test fun outputLimitIsBytesNotChars() {
        assertTrue(PluginGuardRules.outputWithinLimit("{}"))
        assertTrue(PluginGuardRules.outputWithinLimit("a".repeat(PluginGuardRules.MAX_OUTPUT_BYTES)))
        assertFalse(PluginGuardRules.outputWithinLimit("a".repeat(PluginGuardRules.MAX_OUTPUT_BYTES + 1)))
        // 中文 3 字节/字：字符数未超、字节数超也要拦（Python 路径此前无上限）。
        assertFalse(PluginGuardRules.outputWithinLimit("舟".repeat(PluginGuardRules.MAX_OUTPUT_BYTES / 3 + 1)))
    }

    @Test fun autoDisableAtThreeConsecutiveFailures() {
        assertFalse(PluginGuardRules.shouldAutoDisable(0))
        assertFalse(PluginGuardRules.shouldAutoDisable(2))
        assertTrue(PluginGuardRules.shouldAutoDisable(3))
        assertTrue(PluginGuardRules.shouldAutoDisable(4))
    }

    @Test fun trustTiersAndAutoUpdateGate() {
        assertEquals(PluginGuardRules.TrustTier.UNSIGNED_LOCAL,
            PluginGuardRules.trustTier(manifest("")))
        assertEquals(PluginGuardRules.TrustTier.SIGNED_UNVERIFIED,
            PluginGuardRules.trustTier(manifest("sig")))
        assertEquals(PluginGuardRules.TrustTier.OFFICIAL_VERIFIED,
            PluginGuardRules.trustTier(manifest("sig"), signatureVerified = true))
        assertFalse(PluginGuardRules.autoUpdateAllowed(PluginGuardRules.TrustTier.UNSIGNED_LOCAL))
        assertFalse(PluginGuardRules.autoUpdateAllowed(PluginGuardRules.TrustTier.SIGNED_UNVERIFIED))
        assertTrue(PluginGuardRules.autoUpdateAllowed(PluginGuardRules.TrustTier.OFFICIAL_VERIFIED))
    }
}
