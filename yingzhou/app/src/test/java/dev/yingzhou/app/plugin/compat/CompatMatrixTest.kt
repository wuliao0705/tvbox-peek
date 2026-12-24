package dev.yingzhou.app.plugin.compat

import org.junit.Assert.*
import org.junit.Test

class CompatMatrixTest {
    private fun input(text: String) = CompatInput(text.toByteArray(Charsets.UTF_8))

    private val v2 = """{"manifest":{"schema":2,"id":"com.example.reader",
        "name":"阅读","version":"1.0.0","versionCode":1,"author":"映舟",
        "type":"feature","mediaKinds":["novel"],"entry":"main.js",
        "capabilities":["open","search","detail","chapters","content"],
        "permissions":["network","storage","reading"],
        "networkDomains":["*.example.com"],
        "zone":{"id":"yz-reader","title":"阅读","icon":"book","order":50}},
        "script":"function open(){}"}"""

    private fun reader() = CompatConverter.convert(input(v2))

    @Test fun expectedEntriesFromZone() {
        assertEquals(setOf("zone:yz-reader"),
            CompatMatrix.expectedEntries(reader()))
    }

    @Test fun fullMatrixPassesWithGoodObservation() {
        val checks = CompatMatrix.evaluate(reader(), CompatObservation(
            entriesWhenEnabled = setOf("zone:yz-reader"),
            entriesWhenDisabled = emptySet(),
            searchableWhenDisabled = false,
            residueAfterUninstall = emptySet(),
            dataKeptAfterUpdate = true,
            hostAliveAfterCrash = true,
            coreLoopOk = true,
        ))
        assertTrue(checks.joinToString { "${it.id}:${it.verdict}:${it.reason}" },
            CompatMatrix.allPassed(checks))
    }

    @Test fun missingObservationFailsNotPasses() {
        val checks = CompatMatrix.evaluate(reader())
        val entry = checks.first { it.id == "entry_appears" }
        assertEquals(MatrixVerdict.FAIL, entry.verdict)
        assertTrue(entry.reason.contains("缺观察"))
    }

    @Test fun entryNotAppearingFails() {
        val checks = CompatMatrix.evaluate(reader(), CompatObservation(
            entriesWhenEnabled = emptySet()))
        assertEquals(MatrixVerdict.FAIL,
            checks.first { it.id == "entry_appears" }.verdict)
    }

    @Test fun entryLeakingAfterDisableFails() {
        val checks = CompatMatrix.evaluate(reader(), CompatObservation(
            entriesWhenDisabled = setOf("zone:yz-reader"),
            searchableWhenDisabled = true))
        assertEquals(MatrixVerdict.FAIL,
            checks.first { it.id == "entry_disappears" }.verdict)
        assertEquals(MatrixVerdict.FAIL,
            checks.first { it.id == "search_disappears" }.verdict)
    }

    @Test fun uninstallResidueFails() {
        val checks = CompatMatrix.evaluate(reader(), CompatObservation(
            residueAfterUninstall = setOf("zone:yz-reader")))
        assertEquals(MatrixVerdict.FAIL,
            checks.first { it.id == "uninstall_clean" }.verdict)
    }

    @Test fun rejectedResultMatrix() {
        val r = CompatConverter.convert(input("not a plugin"))
        val checks = CompatMatrix.evaluate(r)
        assertEquals(MatrixVerdict.PASS,
            checks.first { it.id == "no_entry_on_reject" }.verdict)
        assertEquals(MatrixVerdict.NOT_APPLICABLE,
            checks.first { it.id == "entry_appears" }.verdict)
        assertTrue(CompatMatrix.allPassed(checks))
    }

    @Test fun confirmInfoCheckPassesAndCatchesMissingDiff() {
        assertEquals(MatrixVerdict.PASS,
            CompatMatrix.confirmInfoCheck(reader()).verdict)
        // 伪造：转换档却无差异 → 确认信息与三档诚实都应 FAIL
        val fake = reader().copy(tier = CompatTier.CONVERTED,
            differences = emptyList(),
            confirmInfo = reader().confirmInfo!!.copy(
                tier = CompatTier.CONVERTED, differences = emptyList()))
        assertEquals(MatrixVerdict.FAIL,
            CompatMatrix.confirmInfoCheck(fake).verdict)
        assertEquals(MatrixVerdict.FAIL,
            CompatMatrix.tierHonestyCheck(fake).verdict)
    }

    @Test fun permissionOverreachDenied() {
        val std = reader().standard!!
        assertTrue(CompatMatrix.checkPermissionUse(std, "network",
            "api.example.com").allowed)
        assertTrue(CompatMatrix.checkPermissionUse(std, "network",
            "example.com").allowed)
        val outside = CompatMatrix.checkPermissionUse(std, "network",
            "evil.other.com")
        assertFalse(outside.allowed)
        assertTrue(outside.reason.contains("不在声明范围"))
        val undeclared = CompatMatrix.checkPermissionUse(std, "download")
        assertFalse(undeclared.allowed)
        assertTrue(undeclared.reason.contains("未声明"))
        assertFalse(CompatMatrix.checkPermissionUse(std, "camera").allowed)
    }

    @Test fun permissionBoundaryCheckPasses() {
        assertEquals(MatrixVerdict.PASS,
            CompatMatrix.permissionBoundaryCheck(reader()).verdict)
    }

    @Test fun coreLoopMissingCapabilityFails() {
        val weak = v2.replace(
            "\"capabilities\":[\"open\",\"search\",\"detail\",\"chapters\",\"content\"]",
            "\"capabilities\":[\"open\"]")
            .replace("\"type\":\"feature\"", "\"type\":\"source\"")
        val r = CompatConverter.convert(input(weak))
        val check = CompatMatrix.coreLoopCheck(r,
            CompatObservation(coreLoopOk = true))
        assertEquals(MatrixVerdict.FAIL, check.verdict)
        assertTrue(check.reason.contains("chapters"))
    }

    @Test fun updateDetectionByVersionCode() {
        val newer = CompatConverter.convert(input(
            v2.replace("\"versionCode\":1", "\"versionCode\":2")))
        assertTrue(CompatMatrix.isUpdateOf(reader(), newer))
        assertFalse(CompatMatrix.isUpdateOf(newer, reader()))
    }

    @Test fun dangerousPermissionRequiresConfirmation() {
        val info = reader().confirmInfo!!
        assertTrue(info.dangerousPermissionLabels.isNotEmpty())
        assertTrue(info.requiresConfirmation)
        assertTrue(info.permissionLabels.any { "访问网络" in it })
    }
}
