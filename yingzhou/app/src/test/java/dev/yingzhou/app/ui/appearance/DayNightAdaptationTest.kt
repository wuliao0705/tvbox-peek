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

    @Test fun surfaceLadderIsMonotonicDayAndNight() {
        // 以对黑对比度作亮度代理：夜间五级逐级变亮，日间逐级变深，不再三档同色。
        fun brightness(c: Long) = inkContrast(c, 0xff000000)
        val night = surfaceLadder(true, 0xFF121922, 0xFF1C2734, 0xFF2A394B,
            0xFF8FB6F9, 0xFFE8EEF6, 0xFF5D7289, 0xFF3A4B5F)
        val nightSteps = listOf(night.lowest, night.low, night.container, night.high, night.highest)
        assertTrue(nightSteps.zipWithNext().all { (a, b) -> brightness(a) < brightness(b) })
        assertTrue(inkContrast(night.outline, night.low) >= 2.3)
        assertTrue(inkContrast(night.outlineVariant, night.low) >= 1.55)
        val day = surfaceLadder(false, 0xFFE9EEF3, 0xFFFBFCFE, 0xFFDCE5EE,
            0xFF2456C8, 0xFF1B2634, 0xFF93A5B9, 0xFFC3D0DD)
        val daySteps = listOf(day.lowest, day.low, day.container, day.high, day.highest)
        assertTrue(daySteps.zipWithNext().all { (a, b) -> brightness(a) > brightness(b) })
        assertTrue(inkContrast(day.outline, day.lowest) >= 2.1)
        assertTrue(inkContrast(day.outlineVariant, day.lowest) >= 1.4)
    }

    @Test fun palettesKeepNightLiftedAndTextLegible() {
        for (name in listOf("ocean", "teal", "slate", "rose", "violet", "amber", "emerald")) {
            val night = appearancePalette(name, true)
            // 夜间底色离纯黑有距离，surface/variant 两级台阶分得开。
            assertTrue(name, inkContrast(night.background, 0xff000000) >= 1.1)
            assertTrue(name, inkContrast(night.surface, 0xff000000) >
                inkContrast(night.background, 0xff000000))
            assertTrue(name, inkContrast(night.surfaceVariant, 0xff000000) >
                inkContrast(night.surface, 0xff000000))
            assertTrue(name, inkContrast(night.onSurfaceVariant, night.surfaceVariant) >= 5.4)
            assertTrue(name, inkContrast(night.onSurface, night.surface) >= 7.0)
            val day = appearancePalette(name, false)
            assertTrue(name, inkContrast(day.onSurfaceVariant, day.surfaceVariant) >= 5.0)
            assertTrue(name, inkContrast(day.onSurface, day.surface) >= 7.0)
        }
        // 底栏描边 alpha 不再压到看不见。
        assertTrue(bottomBarTreatment(true, "liquid", false).borderAlpha >= .6f)
        assertTrue(bottomBarTreatment(false, "liquid", false).borderAlpha >= .7f)
    }

    @Test fun surfaceLadderIsMonotonicDayAndNight() {
        // 以对黑对比度作亮度代理：夜间五级逐级变亮，日间逐级变深，不再三档同色。
        fun brightness(c: Long) = inkContrast(c, 0xff000000)
        val night = surfaceLadder(true, 0xFF121922, 0xFF1C2734, 0xFF2A394B,
            0xFF8FB6F9, 0xFFE8EEF6, 0xFF5D7289, 0xFF3A4B5F)
        val nightSteps = listOf(night.lowest, night.low, night.container, night.high, night.highest)
        assertTrue(nightSteps.zipWithNext().all { (a, b) -> brightness(a) < brightness(b) })
        assertTrue(inkContrast(night.outline, night.low) >= 2.3)
        assertTrue(inkContrast(night.outlineVariant, night.low) >= 1.55)
        val day = surfaceLadder(false, 0xFFE9EEF3, 0xFFFBFCFE, 0xFFDCE5EE,
            0xFF2456C8, 0xFF1B2634, 0xFF93A5B9, 0xFFC3D0DD)
        val daySteps = listOf(day.lowest, day.low, day.container, day.high, day.highest)
        assertTrue(daySteps.zipWithNext().all { (a, b) -> brightness(a) > brightness(b) })
        assertTrue(inkContrast(day.outline, day.lowest) >= 2.1)
        assertTrue(inkContrast(day.outlineVariant, day.lowest) >= 1.4)
    }

    @Test fun palettesKeepNightLiftedAndTextLegible() {
        for (name in listOf("ocean", "teal", "slate", "rose", "violet", "amber", "emerald")) {
            val night = appearancePalette(name, true)
            // 夜间底色离纯黑有距离，surface/variant 两级台阶分得开。
            assertTrue(name, inkContrast(night.background, 0xff000000) >= 1.1)
            assertTrue(name, inkContrast(night.surface, 0xff000000) >
                inkContrast(night.background, 0xff000000))
            assertTrue(name, inkContrast(night.surfaceVariant, 0xff000000) >
                inkContrast(night.surface, 0xff000000))
            assertTrue(name, inkContrast(night.onSurfaceVariant, night.surfaceVariant) >= 5.4)
            assertTrue(name, inkContrast(night.onSurface, night.surface) >= 7.0)
            val day = appearancePalette(name, false)
            assertTrue(name, inkContrast(day.onSurfaceVariant, day.surfaceVariant) >= 5.0)
            assertTrue(name, inkContrast(day.onSurface, day.surface) >= 7.0)
        }
        // 底栏描边 alpha 不再压到看不见。
        assertTrue(bottomBarTreatment(true, "liquid", false).borderAlpha >= .6f)
        assertTrue(bottomBarTreatment(false, "liquid", false).borderAlpha >= .7f)
    }

    @Test fun modeResolution() {
        assertTrue(appearanceIsDark("dark", false))
        assertTrue(!appearanceIsDark("light", true))
        assertTrue(appearanceIsDark("system", true))
        assertTrue(!appearanceIsDark("system", false))
    }
}
