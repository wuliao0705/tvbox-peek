package dev.yingzhou.app.ui

import dev.yingzhou.app.player.PlaybackDisplayOptions
import dev.yingzhou.app.ui.appearance.*
import dev.yingzhou.app.ui.drama.*
import org.junit.Assert.*
import org.junit.Test

class ScreenUpgradeTest {
    @Test fun defaultDramaCommentsHaveCompactFontAndArea() {
        val normal = PlaybackDisplayOptions()
        val layout = dramaDanmakuLayout(412f, 860f, normal)
        assertEquals(62f, layout.topInsetDp, .01f)
        assertEquals(17f, layout.display.danmakuTextSp, .02f)
        assertEquals(.5f, layout.display.danmakuArea, .001f)
        assertEquals(24, layout.display.danmakuDensity)
        assertEquals(17f, normal.danmakuTextSp, .01f)
        assertTrue(layout.display.danmakuBehindControls)
    }
    @Test fun cleanModeNeverParticipatesInCommentsVisibility() {
        repeat(2) {
            assertTrue(dramaDanmakuVisible(true, true))
            assertFalse(dramaDanmakuVisible(false, true))
            assertFalse(dramaDanmakuVisible(true, false))
        }
    }
    @Test fun dramaClampHandlesExtremeAndInvalidPreferences() {
        for (size in listOf(5f, 17f, 36f, Float.NaN)) for (scale in listOf(1f, 1.5f, 2f)) {
            val o = PlaybackDisplayOptions(danmakuTextSp=size, danmakuArea=3f, danmakuDensity=80)
            val x = dramaDanmakuLayout(860f, 412f, o, scale)
            assertEquals(52f, x.topInsetDp, .01f)
            assertTrue(x.display.danmakuTextSp.isFinite())
            assertTrue(x.display.danmakuTextSp in 10f..36f)
            assertEquals(1f, x.display.danmakuArea, .001f)
            assertEquals(80, x.display.danmakuDensity)
        }
    }
    @Test fun navigationRetainsTouchSpaceAtLargeFont() {
        assertEquals(62, navigationHeight(1f))
        assertEquals(12, NavLift)
        assertTrue(navigationHeight(2f) >= 78)
        assertTrue(navigationHeight(3f) > navigationHeight(2f))
    }
    @Test fun wallpaperTextRespondsToImageNotOnlyTheme() {
        assertTrue(wallpaperInkIsDark(WallpaperTone(.95f,.8f,1f),1f,0f,true))
        assertFalse(wallpaperInkIsDark(WallpaperTone(.06f,0f,.1f),1f,0f,false))
        assertTrue(wallpaperInkIsDark(WallpaperTone(.01f,0f,.1f),0f,0f,false))
        assertFalse(wallpaperInkIsDark(WallpaperTone(.99f,.8f,1f),0f,0f,true))
    }
    @Test fun refinedSvgIconsAreReusableAndDistinct() {
        for (name in listOf("danmaku","danmaku-off","home","history","favorite","search","book","library","grid","settings")) {
            assertEquals(256f, appGlyph(name).viewportWidth, .001f)
            assertEquals(24f, appGlyph(name).defaultWidth.value, .001f)
            assertSame(appGlyph(name), appGlyph(name))
        }
        assertNotSame(appGlyph("danmaku"), appGlyph("danmaku-off"))
        assertNotSame(appGlyph("heart"), appGlyph("heart-filled"))
    }
    @Test fun disabledWallpaperKeepsSourceAndEnablesWithoutReimport() {
        val saved = AppearanceState(wallpaperPath = "/private/wallpaper.jpg", wallpaperEnabled = true).normalized()
        assertEquals(saved.wallpaperPath, saved.activeWallpaperPath)
        val paused = saved.copy(wallpaperEnabled = false).normalized()
        assertNull(paused.activeWallpaperPath)
        assertEquals(saved.wallpaperPath, paused.wallpaperPath)
        assertEquals(saved.wallpaperPath, paused.copy(wallpaperEnabled = true).normalized().activeWallpaperPath)
        assertFalse(saved.copy(wallpaperPath = null).normalized().wallpaperEnabled)
    }
    @Test fun legacyWallpaperSwitchHonorsExplicitChoiceAndValidFile() {
        assertTrue(migratedWallpaperEnabled(false, false, true))
        assertFalse(migratedWallpaperEnabled(false, true, false))
        assertFalse(migratedWallpaperEnabled(true, false, true))
        assertTrue(migratedWallpaperEnabled(true, true, true))
        assertFalse(migratedWallpaperEnabled(true, true, false))
    }
    @Test fun everyRefinedPathParsesAndKeepsTheSharedViewport() {
        assertTrue(YingzhouGlyphs.names.size >= 100)
        for (name in YingzhouGlyphs.names) {
            val icon = requireNotNull(YingzhouGlyphs.get(name))
            assertEquals("Yingzhou_" + name, icon.name)
            assertEquals(256f, icon.viewportWidth, .001f)
            assertEquals(256f, icon.viewportHeight, .001f)
            assertEquals(24f, icon.defaultWidth.value, .001f)
            assertEquals(24f, icon.defaultHeight.value, .001f)
            assertTrue(icon.root.size > 0)
        }
        for (name in listOf("home", "film", "book", "settings", "bookmark", "search")) {
            assertNotSame(appGlyph(name), appGlyph("$name-filled"))
        }
    }
}
