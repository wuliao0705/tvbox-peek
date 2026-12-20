package dev.yingzhou.app.player

import dev.yingzhou.app.player.kernel.KernelRegistry
import dev.yingzhou.app.player.kernel.LoudnessLevel
import org.junit.Assert.assertEquals
import org.junit.Test

class KernelRegistryTest {
    @Test fun normalizeKeepsThreeKernels() {
        assertEquals("exo", KernelRegistry.normalize(null))
        assertEquals("exo", KernelRegistry.normalize("exo-media3"))
        assertEquals("exo", KernelRegistry.normalize("unknown"))
        assertEquals("ijk", KernelRegistry.normalize(" IJK "))
        assertEquals("mpv", KernelRegistry.normalize("mpv"))
    }

    @Test fun loudnessDefaultsOffAndGainOrdered() {
        assertEquals(LoudnessLevel.OFF, LoudnessLevel.fromName(null))
        assertEquals(LoudnessLevel.OFF, LoudnessLevel.fromName("bogus"))
        assertEquals(LoudnessLevel.MILD, LoudnessLevel.fromName("MILD"))
        assertEquals(0, LoudnessLevel.OFF.gainMb)
        assert(LoudnessLevel.MILD.gainMb in 1 until LoudnessLevel.STRONG.gainMb)
    }
}
