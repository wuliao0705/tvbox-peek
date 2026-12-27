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
        // 主界面选「用我的壁纸」后适用，播放界面恒不适用。
        assertTrue(wallpaperAppliesToZone(isHome = true, isPlayback = false,
            homeUsesWallpaper = true))
        assertTrue(!wallpaperAppliesToZone(isHome = true, isPlayback = true,
            homeUsesWallpaper = true))
        assertEquals("carousel", AppearanceState().normalized().homeBackgroundMode)
        assertEquals("carousel", AppearanceState(
            homeBackgroundMode = "bad").normalized().homeBackgroundMode)
    }

    @Test fun blockOpacityClampedAndDefaults() {
        assertEquals(DEFAULT_BLOCK_OPACITY, AppearanceState().normalized().blockOpacity, 0f)
        assertEquals(.25f, AppearanceState(blockOpacity = .25f).normalized().blockOpacity, 0f)
        assertEquals(MIN_BLOCK_OPACITY,
            AppearanceState(blockOpacity = 0f).normalized().blockOpacity, 0f)
        assertEquals(1f, AppearanceState(blockOpacity = 9f).normalized().blockOpacity, 0f)
        assertEquals(DEFAULT_BLOCK_OPACITY,
            AppearanceState(blockOpacity = Float.NaN).normalized().blockOpacity, 0f)
    }

    @Test fun historyNormalizedCurrentFirstDedupedCapped() {
        val paths = (1..15).map { "/app/files/appearance/wallpaper-$it.jpg" }
        val state = AppearanceState(
            wallpaperPath = paths[2],
            wallpaperHistory = listOf(paths[0], paths[2], paths[0]) + paths,
            wallpaperEnabled = true).normalized()
        assertEquals(paths[2], state.wallpaperHistory.first())
        assertEquals(state.wallpaperHistory.distinct(), state.wallpaperHistory)
        assertEquals(WALLPAPER_HISTORY_MAX, state.wallpaperHistory.size)
        // 移除当前图后历史保留其余，可切换回。
        val removed = state.copy(wallpaperPath = null,
            wallpaperHistory = state.wallpaperHistory - paths[2]).normalized()
        assertTrue(paths[2] !in removed.wallpaperHistory)
        assertTrue(removed.wallpaperHistory.isNotEmpty())
    }

    @Test fun blockPanelAlphaFollowsSlider() {
        // 无壁纸恒实色；密集面用滑杆值保底 .35；普通面更透。
        assertEquals(1f, blockPanelAlpha(false, true, .1f), 0f)
        assertEquals(.85f, blockPanelAlpha(true, true, .85f), 0f)
        assertEquals(.35f, blockPanelAlpha(true, true, .05f), 0f)
        assertEquals(1f, blockPanelAlpha(true, true, 9f), 0f)
        assertTrue(blockPanelAlpha(true, false, .85f) <
            blockPanelAlpha(true, true, .85f))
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
