package dev.yingzhou.app.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WallpaperStateTest {
    @Test fun enabledAndPathAreIndependent() {
        val path = "/app/files/appearance/wallpaper-test.jpg"
        val hidden = AppearanceState(wallpaperPath = path, wallpaperEnabled = false,
            wallpaperOpacity = .37f, wallpaperBlur = 17f, wallpaperScrim = .61f).normalized()
        assertEquals(path, hidden.wallpaperPath)
        assertNull(hidden.activeWallpaperPath)
        assertEquals(.37f, hidden.wallpaperOpacity)
        assertEquals(17f, hidden.wallpaperBlur)
        assertEquals(.61f, hidden.wallpaperScrim)
        val enabled = hidden.copy(wallpaperEnabled = true).normalized()
        assertEquals(path, enabled.activeWallpaperPath)
    }

    @Test fun emptyPathCannotProduceAnActiveWallpaper() {
        val state = AppearanceState(wallpaperEnabled = true).normalized()
        assertTrue(!state.wallpaperEnabled)
        assertNull(state.activeWallpaperPath)
    }

    @Test fun missingSwitchMigratesOnlyExistingValidLegacyImages() {
        assertTrue(migratedWallpaperEnabled(false, false, true))
        assertTrue(!migratedWallpaperEnabled(false, false, false))
        assertTrue(!migratedWallpaperEnabled(true, false, true))
        assertTrue(migratedWallpaperEnabled(true, true, true))
        assertTrue(!migratedWallpaperEnabled(true, true, false))
    }
}
