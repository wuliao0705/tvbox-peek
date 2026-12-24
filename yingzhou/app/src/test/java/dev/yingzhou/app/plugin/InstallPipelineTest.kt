package dev.yingzhou.app.plugin

import org.junit.Assert.*
import org.junit.Test

// P0-2 统一安装链路单测：格式识别、#sha256= 哈希、签名信任档、
// 确认页顺序固定、落盘计划（更新不丢数据/降级拒）、注册计划、
// 状态机不许跳步、停用消失/卸载/打开中停用失效会话。
class InstallPipelineTest {
    private fun manifest(
        version: String = "1.0.0",
        versionCode: Int = 1,
        permissions: Set<String> = setOf("storage", "network", "download"),
        signature: String = "",
        integrity: Map<String, String> = emptyMap(),
    ) = YzPluginManifest(
        id = "com.a.reader", name = "阅读", version = version,
        versionCode = versionCode, author = "映舟", type = YzPluginType.FEATURE,
        capabilities = setOf("open", "search"), permissions = permissions,
        networkDomains = listOf("example.com"),
        zone = PluginZoneDecl("yz-reading", "阅读"),
        slots = listOf(PluginSlotDecl("search_source", "阅读搜索")),
        signature = signature, integrity = integrity)

    private fun pkg(m: YzPluginManifest = manifest(), script: String = "function open(){}") =
        PluginPackage(m, script)

    private fun installed(m: YzPluginManifest, sha: String) =
        InstalledPlugin(m, enabled = true, installedAt = 0L, scriptSha256 = sha)

    // ---- 格式识别 ----

    @Test fun identifyFormats() {
        assertEquals(PackageFormat.YZP_ZIP,
            InstallPipeline.identifyFormat(byteArrayOf(80, 75, 3, 4, 0)))
        assertEquals(PackageFormat.SINGLE_JSON,
            InstallPipeline.identifyFormat("  {\"manifest\":{}}".toByteArray()))
        assertEquals(PackageFormat.UNKNOWN,
            InstallPipeline.identifyFormat("not a plugin".toByteArray()))
        assertEquals(PackageFormat.UNKNOWN,
            InstallPipeline.identifyFormat(ByteArray(0)))
    }

    @Test fun formatErrorExplainsWhatIsMissing() {
        assertNull(InstallPipeline.formatError("{\"a\":1}".toByteArray()))
        assertTrue(InstallPipeline.formatError(ByteArray(0))!!.contains("为空"))
        assertTrue(InstallPipeline.formatError("hello".toByteArray())!!
            .contains("只支持 .yzp"))
        assertTrue(InstallPipeline.formatError(
            ByteArray(PluginPackage.MAX_PACKAGE + 1))!!.contains("4 MiB"))
    }

    // ---- 哈希校验 ----

    @Test fun packageHashWithLinkFragment() {
        val bytes = "{\"manifest\":{}}".toByteArray()
        val sha = PluginPackage.sha256(bytes)
        // 与 PluginImportRules.parseLink 的 #sha256= 解析对接。
        val link = PluginImportRules.parseLink("https://example.com/r.yzp#sha256=$sha")
        assertTrue(InstallPipeline.verifyPackageHash(bytes, link.expectedSha256).ok)
        val bad = InstallPipeline.verifyPackageHash(bytes, "0".repeat(64))
        assertFalse(bad.ok)
        assertTrue(bad.message.contains("已拒绝"))
        // 未带校验值：放行但明示。
        val none = InstallPipeline.verifyPackageHash(bytes, null)
        assertTrue(none.ok)
        assertNull(none.expectedSha256)
        assertTrue(none.message.contains("未带"))
    }

    @Test fun scriptIntegrityCheck() {
        val good = pkg(manifest(integrity = mapOf("main.js" to pkg().scriptSha256)))
        assertTrue(InstallPipeline.verifyScriptIntegrity(good).ok)
        val bad = pkg(manifest(integrity = mapOf("main.js" to "f".repeat(64))))
        assertFalse(InstallPipeline.verifyScriptIntegrity(bad).ok)
        val undeclared = InstallPipeline.verifyScriptIntegrity(pkg())
        assertTrue(undeclared.ok)
        assertNull(undeclared.expectedSha256)
    }

    // ---- 信任档 ----

    @Test fun unsignedProceedsButNoAutoUpdate() {
        val verdict = InstallPipeline.evaluateTrust(pkg())
        assertTrue(verdict.canProceed)
        assertEquals(PluginSignature.Status.UNSIGNED, verdict.result.status)
        assertEquals(PluginGuardRules.TrustTier.UNSIGNED_LOCAL, verdict.result.tier)
        assertFalse(verdict.result.autoUpdateAllowed)
    }

    @Test fun invalidSignatureRejectedBeforeConfirm() {
        val fakeSig = "ec256:" + PluginSignature.encode(ByteArray(91) { 1 }) +
            ":" + PluginSignature.encode(ByteArray(64) { 2 })
        val verdict = InstallPipeline.evaluateTrust(pkg(manifest(signature = fakeSig)))
        assertEquals(PluginSignature.Status.INVALID, verdict.result.status)
        assertFalse(verdict.canProceed)
        assertTrue(verdict.message.contains("已拒绝"))
    }

    // ---- 确认页 ----

    private fun sheet(existing: InstalledPlugin? = null): InstallPipeline.ConfirmSheet {
        val p = pkg()
        return InstallPipeline.confirmSheet(
            p, InstallSource.LINK, "链接导入 · example.com · 带 sha256 校验",
            InstallPipeline.verifyPackageHash(byteArrayOf(1), null),
            InstallPipeline.evaluateTrust(p), existing)
    }

    @Test fun confirmSheetSectionOrderFixed() {
        assertEquals(
            listOf(InstallPipeline.ConfirmSection.SOURCE,
                InstallPipeline.ConfirmSection.PERMISSIONS,
                InstallPipeline.ConfirmSection.TRUST,
                InstallPipeline.ConfirmSection.NEW_SURFACES),
            sheet().sectionOrder())
        assertFalse(sheet().isUpdate)
    }

    @Test fun confirmSheetPermissionsDangerousFirst() {
        val rows = sheet().sections[1].second
        // download/network 危险权限在前，storage 在后。
        assertEquals(listOf("download", "network", "storage"),
            rows.filter { it.detail in setOf("download", "network", "storage") }
                .map { it.detail })
        assertTrue(rows.first { it.detail == "download" }.dangerous)
        assertFalse(rows.first { it.detail == "storage" }.dangerous)
        assertTrue(rows.any { it.label == "可访问域名" })
    }

    @Test fun confirmSheetShowsNewSurfacesAndUpdate() {
        val rows = sheet().sections[3].second
        assertTrue(rows.any { it.label == "底栏新区块" && it.detail.contains("阅读") })
        assertTrue(rows.any { it.label == "搜索来源" })
        val old = installed(manifest(version = "0.9.0", versionCode = 0), "x")
        val updateSheet = sheet(old)
        assertTrue(updateSheet.isUpdate)
        assertTrue(updateSheet.sections[3].second.any {
            it.label == "更新" && it.detail.contains("数据保留") })
    }

    @Test fun confirmSheetLegacyPermissionsDisclosed() {
        val p = pkg(manifest(permissions = emptySet()))
        val s = InstallPipeline.confirmSheet(p, InstallSource.FILE, "",
            InstallPipeline.verifyPackageHash(byteArrayOf(1), null),
            InstallPipeline.evaluateTrust(p), null)
        val rows = s.sections[1].second
        assertTrue(rows.any { it.label == "遗留兼容" })
        // 遗留兼容按 network+storage 展示，不藏权限。
        assertTrue(rows.any { it.detail == "network" })
    }

    // ---- 落盘计划 ----

    @Test fun persistPlanFreshInstall() {
        val plan = InstallPipeline.persistPlan(pkg(), existing = null)
        assertEquals(InstallPipeline.PersistAction.INSTALL, plan.action)
        assertTrue(plan.canProceed)
        assertFalse(plan.backupOldVersion)
    }

    @Test fun persistPlanUpdatePreservesData() {
        val old = installed(manifest(version = "1.0.0", versionCode = 1), "oldsha")
        val plan = InstallPipeline.persistPlan(
            pkg(manifest(version = "1.1.0", versionCode = 2)), old)
        assertEquals(InstallPipeline.PersistAction.UPDATE, plan.action)
        assertTrue(plan.preserveData)
        assertTrue(plan.preserveEnabledState)
        assertTrue(plan.backupOldVersion)
    }

    @Test fun persistPlanSameVersionSameHashIdempotent() {
        val p = pkg()
        val old = installed(manifest(), p.scriptSha256)
        val plan = InstallPipeline.persistPlan(p, old)
        assertEquals(InstallPipeline.PersistAction.REINSTALL_SAME, plan.action)
        assertTrue(plan.preserveData)
    }

    @Test fun persistPlanDowngradeRejectedUnlessForced() {
        val old = installed(manifest(version = "2.0.0", versionCode = 5), "oldsha")
        val plan = InstallPipeline.persistPlan(pkg(), old)
        assertEquals(InstallPipeline.PersistAction.REJECT_DOWNGRADE, plan.action)
        assertFalse(plan.canProceed)
        val forced = InstallPipeline.persistPlan(pkg(), old, force = true)
        assertTrue(forced.canProceed)
        assertTrue(forced.preserveData)
    }

    // ---- 注册计划 ----

    @Test fun registrationPlanZoneAndSlotsNoDuplicate() {
        val plan = InstallPipeline.registrationPlan(pkg())
        assertEquals("yz-reading", plan.zoneId)
        val slots = plan.slotEntries.map { it.slot }
        // zone 挂 bottom_bar 一次，search_source 一次，不重复。
        assertEquals(listOf("bottom_bar", "search_source"), slots.sorted())
        assertFalse(plan.syncInterfaceSites)
    }

    @Test fun registrationPlanInterfaceSyncsSites() {
        val m = manifest().copy(type = YzPluginType.INTERFACE, zone = null,
            slots = emptyList(),
            content = PluginContentDecl(kind = "interface",
                configUrl = "https://example.com/cfg.json"))
        val plan = InstallPipeline.registrationPlan(pkg(m))
        assertNull(plan.zoneId)
        assertTrue(plan.syncInterfaceSites)
        assertTrue(plan.slotEntries.isEmpty())
    }

    // ---- 状态机 ----

    @Test fun stateMachineHappyPath() {
        var s = InstallPipeline.Session(InstallSource.LINK)
        listOf(InstallStage.FORMAT_IDENTIFIED, InstallStage.HASH_VERIFIED,
            InstallStage.TRUST_EVALUATED, InstallStage.AWAITING_CONFIRM,
            InstallStage.CONFIRMED, InstallStage.PERSIST_PLANNED,
            InstallStage.REGISTERED, InstallStage.DONE).forEach { stage ->
            s = InstallPipeline.advance(s, stage)
        }
        assertTrue(s.isTerminal)
        assertEquals(9, s.history.size)
    }

    @Test fun stateMachineForbidsSkippingConfirm() {
        val s = InstallPipeline.Session(InstallSource.FILE)
        // 不许绕过识别/哈希/信任/确认直达落盘。
        assertFalse(InstallPipeline.canAdvance(s, InstallStage.PERSIST_PLANNED))
        assertFalse(InstallPipeline.canAdvance(s, InstallStage.AWAITING_CONFIRM))
        try {
            InstallPipeline.advance(s, InstallStage.CONFIRMED)
            fail("跳步应抛异常")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("不能从"))
        }
        // 终态不可再推进。
        val rejected = InstallPipeline.advance(s, InstallStage.REJECTED, "哈希对不上")
        assertEquals("哈希对不上", rejected.rejectReason)
        assertFalse(InstallPipeline.canAdvance(rejected, InstallStage.FORMAT_IDENTIFIED))
    }

    @Test fun stateMachineCancelOnlyBeforePersist() {
        var s = InstallPipeline.Session(InstallSource.PASTE)
        s = InstallPipeline.advance(s, InstallStage.FORMAT_IDENTIFIED)
        assertTrue(InstallPipeline.canAdvance(s, InstallStage.CANCELLED))
        // 落盘计划已定后不能假装取消（要走卸载/回退）。
        var t = InstallPipeline.Session(InstallSource.FILE)
        listOf(InstallStage.FORMAT_IDENTIFIED, InstallStage.HASH_VERIFIED,
            InstallStage.TRUST_EVALUATED, InstallStage.AWAITING_CONFIRM,
            InstallStage.CONFIRMED, InstallStage.PERSIST_PLANNED)
            .forEach { t = InstallPipeline.advance(t, it) }
        assertFalse(InstallPipeline.canAdvance(t, InstallStage.CANCELLED))
    }

    // ---- 生命周期 ----

    @Test fun disablePlanRemovesSurfacesKeepsData() {
        val plan = InstallPipeline.disablePlan(installed(manifest(), "sha"), null)
        assertEquals("yz-reading", plan.removedZoneId)
        assertTrue("bottom_bar" in plan.removedSlots)
        assertTrue("search_source" in plan.removedSlots)
        assertTrue(plan.dataRetained)
        assertTrue(plan.sessionActions.isEmpty())
    }

    @Test fun disableWhileOpenInvalidatesSession() {
        val open = InstallPipeline.OpenSession("com.a.reader", "s1")
        val plan = InstallPipeline.disablePlan(installed(manifest(), "sha"), open)
        assertEquals(
            listOf(InstallPipeline.SessionAction.INVALIDATE_SESSION,
                InstallPipeline.SessionAction.CANCEL_REQUESTS,
                InstallPipeline.SessionAction.NAVIGATE_HOME,
                InstallPipeline.SessionAction.SHOW_NOTICE),
            plan.sessionActions)
        assertTrue(plan.notice.contains("已停用"))
        // 打开的是别的插件时不误伤。
        val other = InstallPipeline.disablePlan(installed(manifest(), "sha"),
            InstallPipeline.OpenSession("com.a.other", "s2"))
        assertTrue(other.sessionActions.isEmpty())
    }

    @Test fun uninstallPlanDeletesEverything() {
        val plan = InstallPipeline.uninstallPlan(installed(manifest(), "sha"),
            InstallPipeline.OpenSession("com.a.reader", "s1"))
        assertTrue(plan.deleteScript)
        assertTrue(plan.deletePrivateData)
        assertTrue(plan.deleteSettingsAndSecrets)
        assertTrue(plan.deleteBackup)
        assertEquals("yz-reading", plan.removedZoneId)
        assertTrue(InstallPipeline.SessionAction.NAVIGATE_HOME in plan.sessionActions)
        assertTrue(plan.notice.contains("已卸载"))
    }
}
