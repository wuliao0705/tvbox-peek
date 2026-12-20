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
// ant-video 2.0.6 学习：Python 入口与 versionCode 升级判定（追加类避免改原文件结构）
class YzPluginManifestAntTest {
    private fun base() = YzPluginManifest(
        id = "com.wuliao.demo", name = "演示", version = "1.0.0", versionCode = 1,
        author = "无聊", type = YzPluginType.VIDEO,
        capabilities = setOf("detail", "play"), entry = "main.py",
    )
    @org.junit.Test fun pythonEntryAcceptedOtherRejected() {
        org.junit.Assert.assertTrue(
            YzPluginManifestRules.validate(base(), "0.16.35").isEmpty())
        org.junit.Assert.assertTrue(YzPluginManifestRules.validate(
            base().copy(entry = "main.txt"), "0.16.35").any { ".js 或 .py" in it })
    }
    @org.junit.Test fun versionCodeWinsOverDisplayVersion() {
        // 展示 version 降了但 versionCode 升了 = 升级；反之不是。
        org.junit.Assert.assertTrue(YzPluginManifestRules.isUpgrade(
            base(), base().copy(version = "0.9.0", versionCode = 2)))
        org.junit.Assert.assertFalse(YzPluginManifestRules.isUpgrade(
            base().copy(versionCode = 2), base().copy(version = "9.9.9", versionCode = 1)))
        // 未声明 versionCode 回落 semver，旧包行为不变。
        org.junit.Assert.assertTrue(YzPluginManifestRules.isUpgrade(
            base().copy(versionCode = 0), base().copy(version = "1.1.0", versionCode = 0)))
    }
}
