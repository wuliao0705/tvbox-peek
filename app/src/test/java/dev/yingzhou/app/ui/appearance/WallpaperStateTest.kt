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

    @Test fun effectivePathFollowsSwitch() {
        val path = "/app/files/appearance/wallpaper-test.jpg"
        assertEquals(path, wallpaperEffectivePath(path, true))
        assertNull(wallpaperEffectivePath(path, false))
        assertNull(wallpaperEffectivePath(null, true))
        assertNull(wallpaperEffectivePath(null, false))
    }

    @Test fun panelAlphaOnlyTranslucentWithWallpaper() {
        // 无壁纸面板不透明；有壁纸 dense 面板 .42、普通面 .06（透出壁纸）。
        assertEquals(1f, pageAppearanceAlpha(false, true), 0f)
        assertEquals(1f, pageAppearanceAlpha(false, false), 0f)
        assertEquals(.42f, pageAppearanceAlpha(true, true), 0f)
        assertEquals(.06f, pageAppearanceAlpha(true, false), 0f)
    }

    @Test fun wallpaperExcludedFromHomeAndPlayback() {
        // 主界面沉浸与播放界面不受壁纸影响，其余页面适用。
        assertTrue(!wallpaperAppliesToZone(isHome = true, isPlayback = false))
        assertTrue(!wallpaperAppliesToZone(isHome = false, isPlayback = true))
        assertTrue(wallpaperAppliesToZone(isHome = false, isPlayback = false))
    }

    @Test fun statusLabelFollowsPathAndSwitch() {
        val path = "/app/files/appearance/wallpaper-test.jpg"
        assertEquals("未设置", wallpaperStatusLabel(AppearanceState()))
        assertEquals("未设置", wallpaperStatusLabel(
            AppearanceState(wallpaperEnabled = true).normalized()))
        assertEquals("已启用", wallpaperStatusLabel(
            AppearanceState(wallpaperPath = path, wallpaperEnabled = true)))
        assertEquals("已关闭", wallpaperStatusLabel(
            AppearanceState(wallpaperPath = path, wallpaperEnabled = false)))
    }

    @Test fun missingSwitchMigratesOnlyExistingValidLegacyImages() {
        assertTrue(migratedWallpaperEnabled(false, false, true))
        assertTrue(!migratedWallpaperEnabled(false, false, false))
        assertTrue(!migratedWallpaperEnabled(true, false, true))
        assertTrue(migratedWallpaperEnabled(true, true, true))
        assertTrue(!migratedWallpaperEnabled(true, true, false))
    }
}
