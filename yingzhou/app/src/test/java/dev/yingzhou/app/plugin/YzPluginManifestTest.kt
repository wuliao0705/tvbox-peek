package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

class YzPluginManifestTest {
    private fun sleep() = YzPluginManifest(
        id = "com.wuliao.sleep.fanqie", name = "番茄助眠", version = "1.2.0",
        author = "无聊", type = YzPluginType.SLEEP,
        capabilities = setOf("search", "play", "home"),
    )

    @Test fun validSleepPluginPasses() {
        assertTrue(YzPluginManifestRules.validate(sleep(), "0.14.2").isEmpty())
    }

    @Test fun missingCapabilityRejected() {
        val errors = YzPluginManifestRules.validate(
            sleep().copy(capabilities = setOf("search")), "0.14.2")
        assertTrue(errors.any { "play" in it })
    }

    @Test fun badIdAndHttpUpdateRejected() {
        val errors = YzPluginManifestRules.validate(
            sleep().copy(id = "Sleep", updateUrl = "http://x.example/m.json"), "0.14.2")
        assertEquals(2, errors.size)
    }

    @Test fun homeGroupNormalizedOrDropped() {
        assertEquals("sleep", YzPluginManifestRules.normalizeHomeGroup(" Sleep "))
        assertEquals("", YzPluginManifestRules.normalizeHomeGroup("助眠!"))
    }

    @Test fun versionCompareAndUpgrade() {
        assertTrue(YzPluginManifestRules.compareVersion("1.10.0", "1.9.9") > 0)
        assertTrue(YzPluginManifestRules.isUpgrade(sleep(), sleep().copy(version = "1.3.0")))
        assertFalse(YzPluginManifestRules.isUpgrade(sleep(), sleep().copy(id = "com.other.x")))
    }
}
