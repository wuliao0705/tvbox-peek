package dev.yingzhou.app.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateGateTest {

    private fun configJson(
        enabled: Boolean = true,
        configVersion: Long = 3,
        expiresAt: Long = 1000 + 90L * 24 * 3600,
        minVersionCode: Int = 0,
        latestCode: Int = 25,
        force: Boolean = false,
        apkUrl: String = "https://github.com/wuliao0705/tvbox-peek/releases/download/v0.16.0/yingzhou.apk",
        checksumOverride: String? = null,
    ): String {
        val latest = LatestRelease(latestCode, "0.16.0", apkUrl, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "说明", force)
        val checksum = checksumOverride ?: RemoteConfigParser.sha256Hex(
            RemoteConfigParser.canonical(
                configVersion, 1000, expiresAt, enabled, "维护中", minVersionCode, latest
            )
        )
        return JSONObject()
            .put("schema", 1)
            .put("configVersion", configVersion)
            .put("issuedAt", 1000)
            .put("expiresAt", expiresAt)
            .put("enabled", enabled)
            .put("killMessage", "维护中")
            .put("minVersionCode", minVersionCode)
            .put("latest", JSONObject()
                .put("versionCode", latestCode)
                .put("versionName", "0.16.0")
                .put("apkUrl", apkUrl)
                .put("sha256", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .put("notes", "说明")
                .put("force", force))
            .put("checksum", checksum)
            .toString()
    }

    @Test
    fun `正常配置解析并提示可选更新`() {
        val config = RemoteConfigParser.parse(configJson(), 0)
        assertNotNull(config)
        val d = UpdateDecider.decide(config, 24, 2000)
        assertTrue(d is UpdateDecision.UpdateAvailable && !d.forced)
    }

    @Test
    fun `拉闸生效且带原因`() {
        val config = RemoteConfigParser.parse(configJson(enabled = false), 0)
        val d = UpdateDecider.decide(config, 24, 2000)
        assertTrue(d is UpdateDecision.Killed && d.message == "维护中")
    }

    @Test
    fun `过期配置不拉闸防忘恢复`() {
        val config = RemoteConfigParser.parse(
            configJson(enabled = false, expiresAt = 1500), 0
        )
        val d = UpdateDecider.decide(config, 24, 2000)
        assertTrue(d !is UpdateDecision.Killed)
    }

    @Test
    fun `checksum 错误拒绝解析不拉闸`() {
        val config = RemoteConfigParser.parse(
            configJson(enabled = false, checksumOverride = "deadbeef"), 0
        )
        assertNull(config)
        assertEquals(UpdateDecision.Ok, UpdateDecider.decide(config, 24, 2000))
    }

    @Test
    fun `配置回滚拒绝`() {
        assertNull(RemoteConfigParser.parse(configJson(configVersion = 2), 3))
    }

    @Test
    fun `非 GitHub 下载地址拒绝`() {
        assertNull(RemoteConfigParser.parse(
            configJson(apkUrl = "https://evil.example.com/yingzhou.apk"), 0
        ))
    }

    @Test
    fun `低于 minVersionCode 强制更新`() {
        val config = RemoteConfigParser.parse(configJson(minVersionCode = 25), 0)
        val d = UpdateDecider.decide(config, 24, 2000)
        assertTrue(d is UpdateDecision.UpdateAvailable && d.forced)
    }

    @Test
    fun `已是最新版不提示`() {
        val config = RemoteConfigParser.parse(configJson(), 0)
        assertEquals(UpdateDecision.Ok, UpdateDecider.decide(config, 25, 2000))
    }
}
