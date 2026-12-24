package dev.yingzhou.app.plugin

import dev.yingzhou.app.plugin.compat.CompatFormat
import dev.yingzhou.app.plugin.compat.CompatTier
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

// 接线施工（2026-12-24 路A）：安装链路/转换器接插件中心后的协调器单测。
// 覆盖：四来源统一 prepare、哈希/签名无效拒装不进确认页、歧义选格式、
// 旧格式转换落盘适配（dataKind/插槽摘除/书源拆包）、确认页模型顺序。
class InstallCoordinatorTest {
    private val appVersion = "0.16.39"

    private fun prepare(
        text: String,
        source: InstallSource = InstallSource.FILE,
        detail: String = "test.json",
        sha: String? = null,
        existing: List<InstalledPlugin> = emptyList(),
        forced: CompatFormat? = null,
    ) = InstallCoordinator.prepare(
        text.toByteArray(Charsets.UTF_8), source, detail,
        expectedSha256 = sha, existing = existing,
        appVersion = appVersion, forcedFormat = forced)

    private fun ready(outcome: InstallCoordinator.Outcome) =
        (outcome as InstallCoordinator.Outcome.Ready).prepared

    private fun rejected(outcome: InstallCoordinator.Outcome) =
        outcome as InstallCoordinator.Outcome.Rejected

    private val v1Manifest = """{"schema":1,"id":"com.example.tool","name":"小工具",
        "version":"1.0.0","author":"作者","type":"tool","entry":"main.js",
        "capabilities":["open"],"permissions":["storage"],
        "slots":[{"slot":"settings","title":"小工具"}]}"""
    private val v1 = """{"manifest":$v1Manifest,"script":"function open(){}"}"""

    @Test fun v1ReadyAtAwaitingConfirmWithSheetOrder() {
        val prepared = ready(prepare(v1))
        assertEquals(InstallCoordinator.PayloadKind.SCRIPT, prepared.payloadKind)
        assertEquals(CompatTier.DIRECT, prepared.tier)
        assertEquals(InstallStage.AWAITING_CONFIRM, prepared.session.stage)
        assertEquals(
            listOf(InstallStage.RECEIVED, InstallStage.FORMAT_IDENTIFIED,
                InstallStage.HASH_VERIFIED, InstallStage.TRUST_EVALUATED,
                InstallStage.AWAITING_CONFIRM),
            prepared.session.history)
        assertEquals(
            listOf(InstallPipeline.ConfirmSection.SOURCE,
                InstallPipeline.ConfirmSection.PERMISSIONS,
                InstallPipeline.ConfirmSection.TRUST,
                InstallPipeline.ConfirmSection.NEW_SURFACES),
            prepared.confirmSheet.sectionOrder())
        assertEquals(PluginSignature.Status.UNSIGNED, prepared.trust.result.status)
        assertFalse(prepared.needsForce)
    }

    @Test fun hashMismatchRejectedBeforeConfirm() {
        val outcome = prepare(v1, source = InstallSource.LINK,
            detail = "链接导入 · example.com", sha = "0".repeat(64))
        val r = rejected(outcome)
        assertTrue(r.message.contains("sha256"))
        assertEquals(InstallStage.REJECTED, r.session.stage)
    }

    @Test fun hashMatchReady() {
        val sha = PluginPackage.sha256(v1.toByteArray(Charsets.UTF_8))
        val prepared = ready(prepare(v1, source = InstallSource.LINK,
            detail = "链接导入 · example.com", sha = sha))
        assertTrue(prepared.hash.ok)
        assertEquals(sha, prepared.hash.actualSha256)
    }

    private fun signedJson(script: String, tamperScript: String? = null): String {
        val pair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val manifest = YzPluginManifest(
            id = "com.example.signed", name = "签名工具", version = "1.0.0",
            author = "作者", type = YzPluginType.TOOL, entry = "main.js",
            capabilities = setOf("open"), permissions = setOf("storage"),
            slots = listOf(PluginSlotDecl("settings", "签名工具")))
        val sha = PluginPackage.sha256(script.toByteArray(Charsets.UTF_8))
        val signed = manifest.copy(
            signature = PluginSignature.sign(manifest, sha, pair.public, pair.private))
        return JSONObject()
            .put("manifest", PluginPackage.manifestJson(signed))
            .put("script", tamperScript ?: script).toString()
    }

    @Test fun selfSignedValidReady() {
        val prepared = ready(prepare(signedJson("function open(){}")))
        assertEquals(PluginSignature.Status.VERIFIED_SELF,
            prepared.trust.result.status)
        assertFalse(prepared.trust.result.autoUpdateAllowed)
    }

    @Test fun invalidSignatureRejectedNotConfirmable() {
        val outcome = prepare(signedJson("function open(){}", "evil()"))
        val r = rejected(outcome)
        assertTrue(r.message.contains("签名无效"))
        assertEquals(InstallStage.REJECTED, r.session.stage)
    }

    @Test fun updateDecisionInvalidSignatureIsReject() {
        val old = InstalledPlugin(
            YzPluginManifest(id = "com.example.signed", name = "签名工具",
                version = "1.0.0", author = "作者", type = YzPluginType.TOOL,
                capabilities = setOf("open"), permissions = setOf("storage")),
            enabled = true, installedAt = 0L, scriptSha256 = "old")
        val tampered = JSONObject(signedJson("function open(){}", "evil()"))
        val newManifest = PluginPackage.parseManifest(
            tampered.getJSONObject("manifest")).copy(version = "2.0.0")
        val decision = PluginSignature.updateDecision(old, newManifest,
            PluginPackage.sha256("evil()".toByteArray(Charsets.UTF_8)))
        assertEquals(PluginSignature.UpdateMode.REJECT, decision.mode)
    }

    private val py = """
        # name: 示例源
        from base.spider import Spider
        class Spider(Spider):
            def homeContent(self, filter):
                return self.fetch("https://api.example.com/home")
            def searchContent(self, key, quick, pg):
                return {}
            def detailContent(self, ids):
                return {}
            def playerContent(self, flag, id, vipFlags):
                return {}
    """.trimIndent()

    @Test fun pySourceReadySlotDroppedWithDiff() {
        val prepared = ready(prepare(py, detail = "demo.py"))
        assertEquals(CompatFormat.PY_SOURCE, prepared.format)
        assertEquals("main.py", prepared.main.manifest.entry)
        assertTrue(prepared.main.manifest.slots
            .none { it.slot == "search_source" })
        assertTrue(prepared.differences.any { "搜索来源插槽不挂载" in it })
        assertTrue(YzPluginManifestRules.validate(
            prepared.main.manifest, appVersion).isEmpty())
    }

    private val book = """{"bookSourceName":"示例书源","bookSourceUrl":"https://book.example.com",
        "bookSourceGroup":"小说","searchUrl":"/search?q={{key}}",
        "ruleSearch":{"bookList":".item"},"ruleBookInfo":{"name":"h1"},
        "ruleToc":{"chapterList":"a"},"ruleContent":{"content":"#content"}}"""

    @Test fun bookSourceReadyAsDataPayload() {
        val prepared = ready(prepare(book, detail = "book.json"))
        assertEquals(InstallCoordinator.PayloadKind.BOOK_SOURCE,
            prepared.payloadKind)
        assertEquals("book_source", prepared.main.manifest.dataKind)
        assertEquals("booksource.json", prepared.main.manifest.entry)
        assertTrue("示例书源" in prepared.main.script)
        assertTrue(YzPluginManifestRules.validate(
            prepared.main.manifest, appVersion).isEmpty())
    }

    @Test fun bookArraySplitPayloadPerPlugin() {
        val second = book.replace("示例书源", "第二书源")
            .replace("book.example.com", "book2.example.com")
        val prepared = ready(prepare("[$book,$second]", detail = "books.json"))
        assertEquals(2, prepared.packages.size)
        assertTrue("示例书源" in prepared.packages[0].script)
        assertFalse("第二书源" in prepared.packages[0].script)
        assertTrue("第二书源" in prepared.packages[1].script)
        assertFalse("示例书源" in prepared.packages[1].script)
        assertEquals(2, prepared.persistPlans.size)
    }

    @Test fun audioBookSourceReadyWithoutPlayCapability() {
        val audio = book.replace("\"bookSourceGroup\":\"小说\"",
            "\"bookSourceGroup\":\"听书\",\"bookSourceType\":1")
        val prepared = ready(prepare(audio, detail = "audio.json"))
        assertEquals(YzPluginType.AUDIOBOOK, prepared.main.manifest.type)
        assertEquals("book_source", prepared.main.manifest.dataKind)
    }

    @Test fun haikuoReadyAsDataPayloadWithZone() {
        val haikuo = """{"title":"示例小程序","author":"作者","version":"1.2.3",
            "url":"https://hk.example.com","一级":".list&&a","二级":"*",
            "搜索":"/search?q=**","search_url":"https://hk.example.com/s?q=**"}"""
        val prepared = ready(prepare(haikuo, detail = "rule.json"))
        assertEquals(InstallCoordinator.PayloadKind.HAIKUO_RULE,
            prepared.payloadKind)
        assertEquals("haikuo_rule", prepared.main.manifest.dataKind)
        assertNotNull(prepared.main.manifest.zone)
        assertTrue(prepared.differences.any { "海阔引擎" in it })
    }

    @Test fun themeReadyAsDataPayload() {
        val theme = """{"format":"yingzhou.theme","schemaVersion":1,
            "id":"yingzhou.midnight","name":"午夜","version":"1.0.0","author":"映舟",
            "colors":{"light":{"primary":"#112233"},"dark":{"primary":"#445566"}}}"""
        val prepared = ready(prepare(theme, detail = "midnight.json"))
        assertEquals(InstallCoordinator.PayloadKind.THEME, prepared.payloadKind)
        assertEquals("theme", prepared.main.manifest.dataKind)
        assertEquals("theme.json", prepared.main.manifest.entry)
        assertTrue("yingzhou.theme" in prepared.main.script)
    }

    @Test fun tvboxInterfaceReadyAsInterfacePayload() {
        val tvbox = """{"sites":[
            {"key":"a","name":"站点A","type":1,"api":"https://a.example.com/api.php"},
            {"key":"b","name":"站点B","type":1,"api":"https://b.example.com/api.php"}]}"""
        val prepared = ready(prepare(tvbox, detail = "接口.json"))
        assertEquals(InstallCoordinator.PayloadKind.INTERFACE,
            prepared.payloadKind)
        assertEquals(YzPluginType.INTERFACE, prepared.main.manifest.type)
        assertEquals("interface", prepared.main.manifest.content!!.kind)
        assertTrue(prepared.registrationPlans.first().syncInterfaceSites)
    }

    @Test fun tvboxSingleSiteReady() {
        val site = """{"key":"only","name":"单站","type":1,
            "api":"https://only.example.com/api.php"}"""
        val prepared = ready(prepare(site, detail = "site.json"))
        assertEquals(CompatFormat.TVBOX_SINGLE_SITE, prepared.format)
        assertEquals(listOf("only"),
            prepared.main.manifest.content!!.siteKeys)
    }

    @Test fun ambiguousReturnsCandidatesAndForcedResolves() {
        val both = """{"bookSourceName":"混合","bookSourceUrl":"https://b.example.com",
            "ruleSearch":{},"ruleContent":{},
            "sites":[{"key":"a","name":"A","api":"csp_A"}]}"""
        val outcome = prepare(both, detail = "mixed.json")
        val ambiguous = outcome as InstallCoordinator.Outcome.Ambiguous
        assertTrue(ambiguous.candidates.size >= 2)
        val forced = ready(prepare(both, detail = "mixed.json",
            forced = CompatFormat.BOOK_SOURCE))
        assertEquals(InstallCoordinator.PayloadKind.BOOK_SOURCE,
            forced.payloadKind)
    }

    @Test fun unknownRejectedWithReason() {
        val r = rejected(prepare("hello world, not a plugin", detail = "x.txt"))
        assertTrue(r.message.contains("无法识别"))
    }

    @Test fun emptyRejected() {
        val r = rejected(InstallCoordinator.prepare(ByteArray(0),
            InstallSource.PASTE, "粘贴导入", appVersion = appVersion))
        assertTrue(r.message.contains("为空"))
    }

    @Test fun v2SchemaNormalizedToOneWithDiff() {
        val v2 = """{"manifest":{"schema":2,"id":"com.example.reader",
            "name":"阅读","version":"1.0.0","versionCode":1,"author":"映舟",
            "type":"feature","mediaKinds":["novel"],"entry":"main.js",
            "capabilities":["open","search","detail","chapters","content"],
            "permissions":["network","storage","reading"],
            "networkDomains":["*.example.com"],
            "zone":{"id":"yz-reader","title":"阅读","icon":"book","order":50}},
            "script":"function open(){}"}"""
        val prepared = ready(prepare(v2))
        assertEquals(1, prepared.main.manifest.schema)
        assertTrue(prepared.differences.any { "schema=2" in it })
        assertEquals("yz-reader", prepared.registrationPlans.first().zoneId)
    }

    @Test fun downgradeNeedsForce() {
        val existing = InstalledPlugin(
            YzPluginManifest(id = "com.example.tool", name = "小工具",
                version = "2.0.0", author = "作者", type = YzPluginType.TOOL,
                capabilities = setOf("open"), permissions = setOf("storage")),
            enabled = true, installedAt = 0L, scriptSha256 = "old")
        val prepared = ready(prepare(v1, existing = listOf(existing)))
        assertTrue(prepared.needsForce)
        assertEquals(InstallPipeline.PersistAction.REJECT_DOWNGRADE,
            prepared.persistPlans.first().action)
        assertTrue(prepared.confirmSheet.isUpdate)
    }

    @Test fun confirmBodyOrderAndDifferences() {
        val prepared = ready(prepare(book, detail = "book.json"))
        val body = InstallCoordinator.confirmBody(prepared, "更新原因示例")
        val sourceAt = body.indexOf("【来源】")
        val permAt = body.indexOf("【权限】")
        val trustAt = body.indexOf("【信任档】")
        val surfaceAt = body.indexOf("【带来的新区块】")
        val diffAt = body.indexOf("【转换差异】")
        assertTrue(sourceAt in 0 until permAt)
        assertTrue(permAt < trustAt && trustAt < surfaceAt)
        assertTrue(diffAt > surfaceAt)
        assertTrue("更新原因示例" in body)
        assertTrue("书源" in body)
    }

    @Test fun dataKindRoundTripAndValidate() {
        val manifest = YzPluginManifest(
            id = "compat.book.demo.h12345678", name = "示例书源",
            version = "1.0.0", author = "旧格式转换", type = YzPluginType.NOVEL,
            entry = "booksource.json",
            capabilities = setOf("detail", "chapters", "content"),
            permissions = setOf("network", "storage", "reading"),
            dataKind = "book_source")
        val parsed = PluginPackage.parseManifest(
            PluginPackage.manifestJson(manifest))
        assertEquals("book_source", parsed.dataKind)
        assertTrue(YzPluginManifestRules.validate(manifest, appVersion).isEmpty())
        val unknown = manifest.copy(dataKind = "whatever")
        assertTrue(YzPluginManifestRules.validate(unknown, appVersion)
            .any { "dataKind" in it })
        val scriptEntry = manifest.copy(entry = "main.js")
        assertTrue(YzPluginManifestRules.validate(scriptEntry, appVersion)
            .any { "数据型载荷" in it })
    }

    @Test fun dataKindInSignaturePayload() {
        val pair = KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val manifest = YzPluginManifest(
            id = "com.example.tool", name = "小工具", version = "1.0.0",
            author = "作者", type = YzPluginType.TOOL,
            capabilities = setOf("open"), permissions = setOf("storage"))
        val sha = PluginPackage.sha256("x".toByteArray(Charsets.UTF_8))
        val signed = manifest.copy(signature =
            PluginSignature.sign(manifest, sha, pair.public, pair.private))
        assertEquals(PluginSignature.Status.VERIFIED_SELF,
            PluginSignature.verify(signed, sha).status)
        // 改标数据型载荷必须让验签失败，防绕沙箱。
        assertEquals(PluginSignature.Status.INVALID,
            PluginSignature.verify(
                signed.copy(dataKind = "book_source", entry = "booksource.json"),
                sha).status)
    }
}
