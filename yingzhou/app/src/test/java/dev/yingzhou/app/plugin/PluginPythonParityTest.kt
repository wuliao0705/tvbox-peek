package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// Python 插件权限对等纯规则单测（未本地运行，随打包跑全量；
// bridge.py 强制层已在本地 python 实跑验证）。
class PluginPythonParityTest {
    @Test fun networkAndStorageGates() {
        assertFalse(PluginGuardRules.canUseNetwork(setOf("storage")))
        assertTrue(PluginGuardRules.canUseNetwork(setOf("network")))
        assertFalse(PluginGuardRules.canUseStorage(setOf("network")))
        assertTrue(PluginGuardRules.canUseStorage(setOf("storage")))
    }

    @Test fun domainWhitelistMatchesJs() {
        assertTrue(PluginGuardRules.hostAllowed(emptyList(), "anything.example.com"))
        assertTrue(PluginGuardRules.hostAllowed(listOf("example.com"), "example.com"))
        assertTrue(PluginGuardRules.hostAllowed(listOf("example.com"), "api.example.com"))
        assertFalse(PluginGuardRules.hostAllowed(listOf("example.com"), "badexample.com"))
        assertFalse(PluginGuardRules.hostAllowed(listOf("example.com"), "evil.com"))
    }

    @Test fun kvDroppedWithoutStoragePermission() {
        val kv = mapOf("a" to "1")
        assertTrue(PluginGuardRules.acceptKv(setOf("network"), kv).isEmpty())
        assertEquals(kv, PluginGuardRules.acceptKv(setOf("storage"), kv))
        val many = (1..100).associate { "k$it" to "v" }
        assertEquals(PluginGuardRules.MAX_KV_KEYS,
            PluginGuardRules.acceptKv(setOf("storage"), many).size)
    }

    @Test fun blockedModulesCoverDangerous() {
        for (m in listOf("os", "sys", "subprocess", "socket", "urllib", "ctypes"))
            assertTrue(m, m in PluginGuardRules.BLOCKED_PY_MODULES)
        assertEquals(15_000L, PluginGuardRules.TIMEOUT_MS)
    }
}
