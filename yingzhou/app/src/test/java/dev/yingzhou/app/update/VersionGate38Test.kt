package dev.yingzhou.app.update

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 38：按版本关停 / 强制更新文案与下载直达。 */
class VersionGate38Test {
    private fun json(
        disabled: List<Int> = emptyList(),
        forceMessage: String = "",
        downloadUrl: String = "",
        minVersionCode: Int = 0,
        latestCode: Int = 67,
        expiresAt: Long = 1000 + 90L * 24 * 3600,
        tamperDisabled: Boolean = false,
    ): String {
        val latest = LatestRelease(latestCode, "0.16.33",
            "https://github.com/wuliao0705/tvbox-peek/releases/latest/download/yingzhou.apk", "", "", false)
        val checksum = RemoteConfigParser.sha256Hex(RemoteConfigParser.canonical(
            50, 1000, expiresAt, true, "", minVersionCode, latest,
            if (tamperDisabled) emptyList() else disabled, forceMessage, downloadUrl))
        return JSONObject().put("schema", 1).put("configVersion", 50)
            .put("issuedAt", 1000).put("expiresAt", expiresAt).put("enabled", true)
            .put("killMessage", "").put("minVersionCode", minVersionCode)
            .put("disabledVersionCodes", JSONArray(disabled))
            .put("forceMessage", forceMessage).put("downloadUrl", downloadUrl)
            .put("latest", JSONObject().put("versionCode", latestCode)
                .put("versionName", "0.16.33").put("apkUrl", latest.apkUrl)
                .put("sha256", "").put("notes", "").put("force", false))
            .put("checksum", checksum).toString()
    }

    @Test fun `命中关停名单停用且带下载直达`() {
        val c = RemoteConfigParser.parse(json(disabled = listOf(66, 65)), 0)
        assertNotNull(c)
        val d = UpdateDecider.decide(c, 66, 2000)
        assertTrue(d is UpdateDecision.Killed && d.downloadUrl.endsWith(".apk"))
        assertTrue(UpdateDecider.decide(c, 67, 2000) is UpdateDecision.Ok)
    }

    @Test fun `关停名单被篡改整份拒绝不误杀`() {
        assertNull(RemoteConfigParser.parse(json(disabled = listOf(66), tamperDisabled = true), 0))
    }

    @Test fun `过期配置不关停`() {
        val c = RemoteConfigParser.parse(json(disabled = listOf(66), expiresAt = 1500), 0)
        assertTrue(UpdateDecider.decide(c, 66, 2000) !is UpdateDecision.Killed)
    }

    @Test fun `低于最低版强制且用forceMessage与downloadUrl`() {
        val url = "https://github.com/wuliao0705/tvbox-peek/releases/download/v0.16.33/yingzhou.apk"
        val c = RemoteConfigParser.parse(
            json(minVersionCode = 67, forceMessage = "旧版已停，请更新", downloadUrl = url), 0)
        val d = UpdateDecider.decide(c, 66, 2000)
        assertTrue(d is UpdateDecision.UpdateAvailable && d.forced &&
            d.forceMessage == "旧版已停，请更新" && d.downloadUrl == url)
    }

    @Test fun `非法downloadUrl拒绝`() {
        assertNull(RemoteConfigParser.parse(json(downloadUrl = "https://evil.example/x.apk"), 0))
    }

    @Test fun `旧配置无新字段仍可解析`() {
        val latest = LatestRelease(67, "0.16.33",
            "https://github.com/wuliao0705/tvbox-peek/releases/latest/download/yingzhou.apk", "", "", false)
        val checksum = RemoteConfigParser.sha256Hex(RemoteConfigParser.canonical(
            44, 1000, 1000 + 90L * 24 * 3600, true, "", 0, latest))
        val text = JSONObject().put("schema", 1).put("configVersion", 44)
            .put("issuedAt", 1000).put("expiresAt", 1000 + 90L * 24 * 3600)
            .put("enabled", true).put("killMessage", "").put("minVersionCode", 0)
            .put("latest", JSONObject().put("versionCode", 67).put("versionName", "0.16.33")
                .put("apkUrl", latest.apkUrl).put("sha256", "").put("notes", "").put("force", false))
            .put("checksum", checksum).toString()
        val c = RemoteConfigParser.parse(text, 0)
        assertNotNull(c); assertEquals(emptySet<Int>(), c!!.disabledVersionCodes)
    }
}
