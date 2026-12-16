package dev.yingzhou.app.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
class DayNightAdaptationTest {
    @Test fun nightWallpaperIsDimmedWithScrim() {
        val day = wallpaperTreatment(false, .78f, .12f, 4f)
        val night = wallpaperTreatment(true, .78f, .12f, 4f)
        assertEquals(.78f, day.opacity, .001f)
        assertTrue(night.opacity < day.opacity)
        assertTrue(night.scrim >= .42f)
        assertTrue(night.blur >= 6f)
        assertTrue(night.panelAlpha > day.panelAlpha)
    }

    @Test fun modeResolution() {
        assertTrue(appearanceIsDark("dark", false))
        assertTrue(!appearanceIsDark("light", true))
        assertTrue(appearanceIsDark("system", true))
        assertTrue(!appearanceIsDark("system", false))
    }
}
