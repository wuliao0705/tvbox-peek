package dev.yingzhou.app.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleDayNightTest {
    @Test fun scheduleHours() {
        assertTrue(appearanceIsDarkAt("schedule", false, 19))
        assertTrue(appearanceIsDarkAt("schedule", false, 23))
        assertTrue(appearanceIsDarkAt("schedule", false, 0))
        assertTrue(appearanceIsDarkAt("schedule", false, 6))
        assertFalse(appearanceIsDarkAt("schedule", true, 7))
        assertFalse(appearanceIsDarkAt("schedule", true, 12))
        assertFalse(appearanceIsDarkAt("schedule", true, 18))
    }
    @Test fun otherModesUnaffectedByHour() {
        assertTrue(appearanceIsDarkAt("dark", false, 12))
        assertFalse(appearanceIsDarkAt("light", true, 23))
        assertTrue(appearanceIsDarkAt("system", true, 12))
        assertFalse(appearanceIsDarkAt("unknown", false, 23))
    }
    @Test fun normalizedKeepsScheduleAndFontCap() {
        val state = AppearanceState(themeMode = "schedule", fontScale = 1.5f).normalized()
        assertEquals("schedule", state.themeMode)
        assertEquals(1.30f, state.fontScale, 0.001f)
        assertEquals("system", AppearanceState(themeMode = "bogus").normalized().themeMode)
    }
    @Test fun defaultFollowsSystemNotLight() {
        assertEquals("system", AppearanceState().themeMode)
        assertEquals("system", AppearanceState().normalized().themeMode)
    }
    @Test fun legacyImplicitLightMigratesToSystemOnce() {
        // 旧版无标记：隐式落盘的 light 转跟随系统，其余存量选择保留。
        assertEquals("system", migratedThemeMode(false, "light"))
        assertEquals("dark", migratedThemeMode(false, "dark"))
        assertEquals("system", migratedThemeMode(false, "system"))
        assertEquals("schedule", migratedThemeMode(false, "schedule"))
        assertEquals("system", migratedThemeMode(false, null))
        assertEquals("system", migratedThemeMode(false, "bogus"))
    }
    @Test fun manualChoiceKeptAfterMigration() {
        // 带标记后手动选什么记什么，重启不回浅色。
        assertEquals("light", migratedThemeMode(true, "light"))
        assertEquals("dark", migratedThemeMode(true, "dark"))
        assertEquals("schedule", migratedThemeMode(true, "schedule"))
        assertEquals("system", migratedThemeMode(true, null))
    }
    @Test fun flipDelayBounded() {
        val delay = millisUntilScheduleFlip(System.currentTimeMillis())
        assertTrue(delay in 1_000L..24 * 60 * 60 * 1000L)
    }
}
