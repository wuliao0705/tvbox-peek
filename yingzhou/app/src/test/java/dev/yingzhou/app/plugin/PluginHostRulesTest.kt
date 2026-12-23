package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

// 路5+优化34：页面描述/签名验签/功能区块/链接导入校验单测（写好不运行，随打包跑）。
class PluginHostRulesTest {
    private fun manifest(
        signature: String = "",
        zone: PluginZoneDecl? = null,
        slots: List<PluginSlotDecl> = emptyList(),
    ) = YzPluginManifest(
        id = "com.demo.reader", name = "阅读插件", version = "1.0.0", versionCode = 1,
        author = "映舟", type = YzPluginType.FEATURE,
        capabilities = setOf("open", "action"), permissions = setOf("storage"),
        slots = slots, zone = zone, signature = signature)

    @Test fun pageParseClampsAndDropsBadEntries() {
        val page = PluginPageRules.parse(
            """{"title":"阅读","body":"正文","items":[
                {"title":"书一","subtitle":"作者","badge":"在读"},{"subtitle":"无标题丢弃"}],
               "actions":[{"id":"shelf","label":"书架","primary":true},
                {"id":"shelf","label":"重复丢弃"},{"id":"bad id!","label":"坏 id"}]}""",
            "兜底")
        assertEquals("阅读", page.title)
        assertEquals(1, page.items.size)
        assertEquals(1, page.actions.size)
        assertTrue(page.actions[0].primary)
        assertEquals("兜底", PluginPageRules.parse("""{"body":"x"}""", "兜底").title)
        assertThrows(IllegalArgumentException::class.java) {
            PluginPageRules.parse("not json", "兜底")
        }
    }

    @Test fun signatureVerifySelfOfficialAndTamper() {
        val pair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val sha = PluginPackage.sha256("script".toByteArray())
        val unsigned = manifest()
        assertEquals(PluginSignature.Status.UNSIGNED,
            PluginSignature.verify(unsigned, sha).status)
        val signed = unsigned.copy(signature =
            PluginSignature.sign(unsigned, sha, pair.public, pair.private))
        val self = PluginSignature.verify(signed, sha)
        assertEquals(PluginSignature.Status.VERIFIED_SELF, self.status)
        assertFalse(self.autoUpdateAllowed)
        val official = PluginSignature.verify(signed, sha, setOf(self.fingerprint))
        assertEquals(PluginSignature.Status.VERIFIED_OFFICIAL, official.status)
        assertTrue(official.autoUpdateAllowed)
        // 改脚本哈希或加权限都让验签失败。
        assertEquals(PluginSignature.Status.INVALID,
            PluginSignature.verify(signed, PluginPackage.sha256("evil".toByteArray())).status)
        assertEquals(PluginSignature.Status.INVALID, PluginSignature.verify(
            signed.copy(permissions = setOf("storage", "network")), sha).status)
        assertTrue(PluginSignature.sameSigner(signed, signed.copy(version = "2.0.0")))
    }

    @Test fun updateDecisionNeverAutoWithoutOfficialPin() {
        val pair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val sha = PluginPackage.sha256("v2".toByteArray())
        val old = InstalledPlugin(manifest(), true, 0L, "old")
        val new = manifest().copy(version = "2.0.0", versionCode = 2)
        val signedNew = new.copy(signature =
            PluginSignature.sign(new, sha, pair.public, pair.private))
        // 自签名未钉扎：只能确认，不能自动装。
        assertEquals(PluginSignature.UpdateMode.CONFIRM,
            PluginSignature.updateDecision(old, signedNew, sha).mode)
        // 官方钉扎 + 同签名者 + 版本递增才自动。
        val oldSigned = InstalledPlugin(
            manifest().copy(signature = PluginSignature.sign(
                manifest(), "old", pair.public, pair.private)), true, 0L, "old")
        val print = PluginSignature.signerFingerprint(signedNew)
        assertEquals(PluginSignature.UpdateMode.AUTO,
            PluginSignature.updateDecision(oldSigned, signedNew, sha, setOf(print)).mode)
        // 签名者变更强提醒走确认。
        val other = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val hijacked = new.copy(signature =
            PluginSignature.sign(new, sha, other.public, other.private))
        val decision = PluginSignature.updateDecision(
            oldSigned, hijacked, sha, setOf(print))
        assertEquals(PluginSignature.UpdateMode.CONFIRM, decision.mode)
        assertTrue("签名者" in decision.reason)
    }

    @Test fun zoneMountsBottomBarAndDedupsWithSlot() {
        val zoneOnly = InstalledPlugin(
            manifest(zone = PluginZoneDecl("yz-reading", "阅读", "book", 50)), true, 0L, "")
        assertEquals(listOf("阅读"),
            PluginSlots.visible(listOf(zoneOnly), "bottom_bar").map { it.title })
        val both = InstalledPlugin(manifest(
            zone = PluginZoneDecl("yz-reading", "阅读", "book", 50),
            slots = listOf(PluginSlotDecl("bottom_bar", "阅读", "book", 50))),
            true, 0L, "")
        assertEquals(1, PluginSlots.visible(listOf(both), "bottom_bar").size)
        assertTrue(PluginSlots.visible(
            listOf(zoneOnly.copy(enabled = false)), "bottom_bar").isEmpty())
        // 区块校验：冒名内置/缺 open 拒装。
        assertTrue(YzPluginManifestRules.validate(
            manifest(zone = PluginZoneDecl("reading", "阅读")), "0.16.38")
            .any { "内置区块" in it })
        assertTrue(YzPluginManifestRules.validate(
            manifest(zone = PluginZoneDecl("yz-reading", "阅读"))
                .copy(capabilities = setOf("action")), "0.16.38")
            .any { "open" in it })
    }

    @Test fun examplePluginDeclaresZoneAndFourSlots() {
        val pkg = PluginPackage.read(
            PluginExamples.readingDemoJson().toByteArray(Charsets.UTF_8), "0.16.38")
        assertEquals("yz-reading", pkg.manifest.zone?.id)
        assertEquals(setOf("open", "action", "shelf", "on_event"), pkg.manifest.capabilities)
        val installed = InstalledPlugin(pkg.manifest, true, 0L, pkg.scriptSha256)
        assertEquals(1, PluginSlots.visible(listOf(installed), "bottom_bar").size)
        assertEquals(1, PluginSlots.visible(listOf(installed), "home_card").size)
        assertEquals(1, PluginSlots.visible(listOf(installed), "settings").size)
        assertEquals(1, PluginSlots.visible(listOf(installed), "player_action").size)
        assertEquals(1, PluginSlots.visible(listOf(installed), "home_shelf").size)
        assertEquals(1, PluginSlots.visible(listOf(installed), "detail_action").size)
        assertTrue(pkg.script.contains("function action"))
    }

    @Test fun linkImportValidationAndChecksum() {
        val bytes = "pkg".toByteArray()
        val sha = PluginPackage.sha256(bytes)
        val link = PluginImportRules.parseLink("https://example.com/p.yzp#sha256=$sha")
        assertEquals("https://example.com/p.yzp", link.url)
        assertEquals("example.com", link.host)
        assertEquals(sha, link.expectedSha256)
        PluginImportRules.verifyDownload(bytes, link.expectedSha256)
        assertThrows(IllegalArgumentException::class.java) {
            PluginImportRules.verifyDownload("evil".toByteArray(), sha)
        }
        assertThrows(IllegalArgumentException::class.java) {
            PluginImportRules.parseLink("http://example.com/p.yzp")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PluginImportRules.parseLink("https://user:pass@example.com/p.yzp")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PluginImportRules.parseLink("https://example.com/p.yzp#sha256=xyz")
        }
        assertNull(PluginImportRules.parseLink("https://example.com/p.json").expectedSha256)
    }

    @Test fun base64UrlRoundTrip() {
        for (size in 0..17) {
            val bytes = ByteArray(size) { (it * 37 + 11).toByte() }
            assertArrayEquals(bytes, PluginSignature.decode(PluginSignature.encode(bytes))
                ?: ByteArray(0).also { if (size > 0) fail("decode null") })
        }
        assertNull(PluginSignature.decode("not*base64"))
    }
}
