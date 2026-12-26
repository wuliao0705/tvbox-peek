package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyPageTest {
    @Test fun repeatThrottled() {
        assertTrue(VolumeKeyRepeatRules.shouldTurn(0, 1000, 1000))
        assertFalse(VolumeKeyRepeatRules.shouldTurn(1, 1100, 1000))
        assertTrue(VolumeKeyRepeatRules.shouldTurn(2, 1220, 1000))
    }
    @Test fun unregisterKeepsNewerHandler() {
        val old: (Int) -> Boolean = { false }
        val newer: (Int) -> Boolean = { it > 0 }
        VolumeKeyPageBus.register(old)
        VolumeKeyPageBus.register(newer)
        VolumeKeyPageBus.unregister(old)
        assertTrue(VolumeKeyPageBus.dispatch(1))
        assertFalse(VolumeKeyPageBus.dispatch(-1))
        VolumeKeyPageBus.unregister(newer)
        assertFalse(VolumeKeyPageBus.dispatch(1))
    }
    @Test fun handlerExceptionFallsBackToVolume() {
        val bad: (Int) -> Boolean = { error("boom") }
        VolumeKeyPageBus.register(bad)
        assertEquals(false, VolumeKeyPageBus.dispatch(1))
        VolumeKeyPageBus.unregister(bad)
    }
}
