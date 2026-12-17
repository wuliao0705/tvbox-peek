package dev.yingzhou.app.update

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateHardeningTest {
    private fun json(
        enabled: Any = true, minVersionCode: Int = 0, latestCode: Int = 57,
        apkUrl: String = "https://github.com/wuliao0705/tvbox-peek/releases/latest/download/yingzhou.apk",
        issuedAt: Long = 1000, expiresAt: Long = 1000 + 90L * 24 * 3600,
        force: Any = false, versionName: String = "0.16.23",
    ): String {
        val latest = LatestRelease(latestCode, versionName, apkUrl, "", "说明", force == true)
        val checksum = RemoteConfigParser.sha256Hex(RemoteConfigParser.canonical(
            34, issuedAt, expiresAt, enabled == true, "", minVersionCode, latest))
        return JSONObject().put("schema", 1).put("configVersion", 34)
            .put("issuedAt", issuedAt).put("expiresAt", expiresAt)
            .put("enabled", enabled).put("killMessage", "")
            .put("minVersionCode", minVersionCode)
            .put("latest", JSONObject().put("versionCode", latestCode)
                .put("versionName", versionName).put("apkUrl", apkUrl)
                .put("sha256", "").put("notes", "说明").put("force", force))
            .put("checksum", checksum).toString()
    }

    @Test fun enabledStringRejectedNotKilled() {
        assertNull(RemoteConfigParser.parse(json(enabled = "yes"), 0))
    }
    @Test fun forceStringRejected() {
        assertNull(RemoteConfigParser.parse(json(force = "yes"), 0))
    }
    @Test fun minAboveLatestRejected() {
        assertNull(RemoteConfigParser.parse(json(minVersionCode = 99), 0))
    }
    @Test fun nonApkAndPortUrlsRejected() {
        assertNull(RemoteConfigParser.parse(json(apkUrl = "https://github.com/x/releases"), 0))
        assertNull(RemoteConfigParser.parse(
            json(apkUrl = "https://github.com:8443/x/y.apk"), 0))
        assertNull(RemoteConfigParser.parse(
            json(apkUrl = "https://github.com@evil.example/x.apk"), 0))
    }
    @Test fun futureIssuedAndInvertedExpiryRejected() {
        assertNull(RemoteConfigParser.parse(json(issuedAt = 9_999_999_000), 0, nowSec = 2000))
        assertNull(RemoteConfigParser.parse(json(issuedAt = 5000, expiresAt = 4000), 0))
    }
    @Test fun badVersionNameRejected() {
        assertNull(RemoteConfigParser.parse(json(versionName = "新版"), 0))
        assertNotNull(RemoteConfigParser.parse(json(), 0))
    }
    @Test fun expiredConfigStillOffersOptionalUpdateNotKill() {
        val config = RemoteConfigParser.parse(
            json(enabled = false, expiresAt = 1500, force = true), 0)
        val decision = UpdateDecider.decide(config, 56, 2000)
        assertTrue(decision is UpdateDecision.UpdateAvailable && !decision.forced)
    }
    @Test fun unknownCurrentVersionNeverForced() {
        val config = RemoteConfigParser.parse(json(force = true), 0)
        assertEquals(UpdateDecision.Ok, UpdateDecider.decide(config, 0, 2000))
    }
    @Test fun artifactPolicyRejectsDowngrade() {
        assertTrue(!UpdateArtifactPolicy.admit(56, 56,
            "https://github.com/x/y.apk", ""))
        assertTrue(UpdateArtifactPolicy.admit(56, 57,
            "https://github.com/x/y.apk", ""))
    }
}
