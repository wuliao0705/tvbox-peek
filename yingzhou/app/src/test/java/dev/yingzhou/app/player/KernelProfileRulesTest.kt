package dev.yingzhou.app.player

import dev.yingzhou.app.player.kernel.KernelOptions
import dev.yingzhou.app.player.kernel.KernelProfileRules
import dev.yingzhou.app.player.kernel.KernelSelectionRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 哥哥 2026-12-26「要真的可以用」：设置页改首选/专属项，
 *  下一次播放必须真换核/重建，不被旧内核实例吞掉。 */
class KernelProfileRulesTest {
    @Test fun manualPreferredWinsOnNextPlayback() {
        // 设置页 Media3→MPV 落盘后，服务里还是 exo：下次播放目标 MPV。
        assertEquals("mpv", KernelProfileRules.targetId(
            "mpv", "mpv", "exo", autoTarget = null,
            autoSwitchedSameIdentity = false))
        assertEquals("ijk", KernelProfileRules.targetId(
            "ijk", "ijk", "mpv", autoTarget = null,
            autoSwitchedSameIdentity = false))
    }

    @Test fun autoPickAndSameIdentityFallbackRespected() {
        assertEquals("mpv", KernelProfileRules.targetId(
            KernelSelectionRules.AUTO, "exo", "exo", autoTarget = "mpv",
            autoSwitchedSameIdentity = false))
        // 本集回退/杜比自动切的核同集不抢回首选。
        assertEquals("ijk", KernelProfileRules.targetId(
            "exo", "exo", "ijk", autoTarget = null,
            autoSwitchedSameIdentity = true))
    }

    @Test fun exclusiveOptionChangeForcesRebuild() {
        val applied = KernelOptions(preferredKernel = "exo")
        assertFalse(KernelProfileRules.optionsChanged(applied, applied.copy()))
        // 只改首选名且当前核不变：不重建。
        assertFalse(KernelProfileRules.optionsChanged(applied,
            applied.copy(preferredKernel = KernelSelectionRules.AUTO)))
        // 专属项任一变化：同核也必须重建才真生效。
        assertTrue(KernelProfileRules.optionsChanged(applied,
            applied.copy(exoTunneling = true)))
        assertTrue(KernelProfileRules.optionsChanged(applied,
            applied.copy(mpvInterpolation = true)))
        assertTrue(KernelProfileRules.optionsChanged(applied,
            applied.copy(ijkAccurateSeek = false)))
        assertTrue(KernelProfileRules.optionsChanged(null, applied))
    }
}
