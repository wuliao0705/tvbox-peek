package dev.yingzhou.app.ui.player

import dev.yingzhou.app.ui.player.PlayerFormRules.BackAction
import dev.yingzhou.app.ui.player.PlayerFormRules.MiniSessionAction
import dev.yingzhou.app.ui.player.PlayerFormRules.Orientation
import dev.yingzhou.app.ui.player.PlayerFormRules.PlayerForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化58 路1 形态地基：竖屏全屏解绑横屏、返回落小窗、小窗尺寸吸附。 */
class PlayerFormRulesTest {

    @Test fun `portrait video detection by real aspect`() {
        assertTrue(PlayerFormRules.isPortraitVideo(9f / 16f))
        assertTrue(PlayerFormRules.isPortraitVideo(0.8f)) // 4:5 竖版
        assertFalse(PlayerFormRules.isPortraitVideo(1f)) // 方形按横版
        assertFalse(PlayerFormRules.isPortraitVideo(16f / 9f))
        assertFalse(PlayerFormRules.isPortraitVideo(null)) // 未出画
        assertFalse(PlayerFormRules.isPortraitVideo(0f))
        assertFalse(PlayerFormRules.isPortraitVideo(Float.NaN))
    }

    @Test fun `fullscreen target follows aspect not label`() {
        assertEquals(PlayerForm.PORTRAIT_FULLSCREEN,
            PlayerFormRules.fullscreenTarget(9f / 16f))
        assertEquals(PlayerForm.LANDSCAPE_FULLSCREEN,
            PlayerFormRules.fullscreenTarget(16f / 9f))
        // 比例未知沿用旧行为进横屏，出画后再点按真实比例走。
        assertEquals(PlayerForm.LANDSCAPE_FULLSCREEN,
            PlayerFormRules.fullscreenTarget(null))
    }

    @Test fun `toggle fullscreen enters by aspect and exits to base`() {
        assertEquals(PlayerForm.PORTRAIT_FULLSCREEN,
            PlayerFormRules.toggleFullscreen(PlayerForm.PORTRAIT, false, 9f / 16f))
        assertEquals(PlayerForm.LANDSCAPE_FULLSCREEN,
            PlayerFormRules.toggleFullscreen(PlayerForm.INLINE, true, 16f / 9f))
        assertEquals(PlayerForm.PORTRAIT,
            PlayerFormRules.toggleFullscreen(PlayerForm.PORTRAIT_FULLSCREEN, false, 9f / 16f))
        assertEquals(PlayerForm.INLINE,
            PlayerFormRules.toggleFullscreen(PlayerForm.LANDSCAPE_FULLSCREEN, true, 16f / 9f))
        // 小窗/PiP 不走全屏键，原样返回防误切换。
        assertEquals(PlayerForm.MINI,
            PlayerFormRules.toggleFullscreen(PlayerForm.MINI, false, 9f / 16f))
        assertEquals(PlayerForm.PIP,
            PlayerFormRules.toggleFullscreen(PlayerForm.PIP, false, 16f / 9f))
    }

    @Test fun `orientation and system bars per form`() {
        // 竖屏全屏藏栏但锁竖，绝不被传感器翻横。
        assertEquals(Orientation.PORTRAIT,
            PlayerFormRules.orientation(PlayerForm.PORTRAIT_FULLSCREEN))
        assertTrue(PlayerFormRules.hideSystemBars(PlayerForm.PORTRAIT_FULLSCREEN))
        assertEquals(Orientation.SENSOR_LANDSCAPE,
            PlayerFormRules.orientation(PlayerForm.LANDSCAPE_FULLSCREEN))
        assertTrue(PlayerFormRules.hideSystemBars(PlayerForm.LANDSCAPE_FULLSCREEN))
        assertEquals(Orientation.PORTRAIT,
            PlayerFormRules.orientation(PlayerForm.INLINE))
        assertFalse(PlayerFormRules.hideSystemBars(PlayerForm.PORTRAIT))
        assertFalse(PlayerFormRules.hideSystemBars(PlayerForm.MINI))
        // PiP 方向/系统栏归系统窗口，App 不强改。
        assertEquals(Orientation.UNSPECIFIED,
            PlayerFormRules.orientation(PlayerForm.PIP))
        assertFalse(PlayerFormRules.hideSystemBars(PlayerForm.PIP))
    }

    @Test fun `info pane only in portrait split`() {
        assertTrue(PlayerFormRules.showInfoPane(PlayerForm.PORTRAIT))
        for (form in PlayerForm.entries - PlayerForm.PORTRAIT) {
            assertFalse(form.name, PlayerFormRules.showInfoPane(form))
        }
    }

    @Test fun `container aspect unclamped in fullscreen`() {
        // 内联/分屏封顶 4:5 防顶出详情；全屏竖版满屏不压扁。
        assertEquals(0.8f,
            PlayerFormRules.containerAspect(PlayerForm.INLINE, 9f / 16f), 0.001f)
        assertEquals(0.8f,
            PlayerFormRules.containerAspect(PlayerForm.PORTRAIT, 9f / 16f), 0.001f)
        assertEquals(9f / 16f,
            PlayerFormRules.containerAspect(PlayerForm.PORTRAIT_FULLSCREEN, 9f / 16f), 0.001f)
        assertEquals(21f / 9f,
            PlayerFormRules.containerAspect(PlayerForm.LANDSCAPE_FULLSCREEN, 21f / 9f), 0.001f)
        // 未出画 16:9 占位不跳版。
        assertEquals(16f / 9f,
            PlayerFormRules.containerAspect(PlayerForm.PORTRAIT_FULLSCREEN, null), 0.001f)
    }

    @Test fun `can minimize only with playable item`() {
        assertTrue(PlayerFormRules.canMinimize(
            hasItem = true, ended = false, hasProblem = false))
        assertFalse(PlayerFormRules.canMinimize(
            hasItem = false, ended = false, hasProblem = false))
        assertFalse(PlayerFormRules.canMinimize(
            hasItem = true, ended = true, hasProblem = false))
        assertFalse(PlayerFormRules.canMinimize(
            hasItem = true, ended = false, hasProblem = true))
    }

    @Test fun `can minimize only from portrait split form`() {
        // 优化59 路C：只有独立页竖屏分屏返回落小窗；内联返回退
        // 详情、全屏返回先退全屏，都不许直接落小窗。
        assertTrue(PlayerFormRules.canMinimize(
            PlayerForm.PORTRAIT, hasItem = true, ended = false, hasProblem = false))
        for (form in PlayerForm.entries - PlayerForm.PORTRAIT) {
            assertFalse(form.name, PlayerFormRules.canMinimize(
                form, hasItem = true, ended = false, hasProblem = false))
        }
        assertFalse(PlayerFormRules.canMinimize(
            PlayerForm.PORTRAIT, hasItem = true, ended = true, hasProblem = false))
    }

    @Test fun `back chain panel then fullscreen then mini then exit`() {
        assertEquals(BackAction.CLOSE_PANEL,
            PlayerFormRules.backAction(PlayerForm.PORTRAIT, panelOpen = true, canMini = true))
        assertEquals(BackAction.CLOSE_PANEL,
            PlayerFormRules.backAction(PlayerForm.PORTRAIT_FULLSCREEN, panelOpen = true, canMini = true))
        // 全屏先退全屏，不直接落小窗。
        assertEquals(BackAction.EXIT_FULLSCREEN,
            PlayerFormRules.backAction(PlayerForm.PORTRAIT_FULLSCREEN, panelOpen = false, canMini = true))
        assertEquals(BackAction.EXIT_FULLSCREEN,
            PlayerFormRules.backAction(PlayerForm.LANDSCAPE_FULLSCREEN, panelOpen = false, canMini = false))
        // 基础形态返回落小窗续播（独立页与内联同链）。
        assertEquals(BackAction.TO_MINI,
            PlayerFormRules.backAction(PlayerForm.PORTRAIT, panelOpen = false, canMini = true))
        assertEquals(BackAction.TO_MINI,
            PlayerFormRules.backAction(PlayerForm.INLINE, panelOpen = false, canMini = true))
        // 不可小窗（失败/播完/宿主不提供）真退出停播。
        assertEquals(BackAction.EXIT,
            PlayerFormRules.backAction(PlayerForm.PORTRAIT, panelOpen = false, canMini = false))
    }

    @Test fun `mini size keeps aspect within design bounds`() {
        val portrait = PlayerFormRules.miniSize(9f / 16f, screenWidthDp = 400f)
        assertEquals(180f, portrait.widthDp, 0.5f)
        assertEquals(320f, portrait.heightDp, 0.5f)
        val landscape = PlayerFormRules.miniSize(16f / 9f, screenWidthDp = 400f)
        assertEquals(256f, landscape.widthDp, 0.5f)
        assertEquals(144f, landscape.heightDp, 0.5f)
        // 窄屏不超屏宽减双边距。
        val narrow = PlayerFormRules.miniSize(16f / 9f, screenWidthDp = 240f)
        assertTrue(narrow.widthDp <= 240f - PlayerFormRules.MINI_MARGIN_DP * 2 + 0.5f)
        // 超长竖版高封顶并保形。
        val tall = PlayerFormRules.miniSize(0.4f, screenWidthDp = 400f)
        assertTrue(tall.heightDp <= PlayerFormRules.MINI_MAX_HEIGHT_DP + 0.5f)
        assertEquals(0.4f, tall.widthDp / tall.heightDp, 0.01f)
        // 比例未知按 16:9。
        assertEquals(landscape, PlayerFormRules.miniSize(null, screenWidthDp = 400f))
    }

    @Test fun `mini snap to nearest safe edge and clamp drag`() {
        val size = PlayerFormRules.MiniSize(180f, 320f)
        val left = PlayerFormRules.snapMini(40f, 500f, size, 400f, 800f)
        assertEquals(PlayerFormRules.MINI_MARGIN_DP, left.xDp, 0.01f)
        assertEquals(500f - 32f, left.yDp, 0.01f) // y 超上限钳回安全区
        val right = PlayerFormRules.snapMini(300f, 100f, size, 400f, 800f)
        assertEquals(400f - 180f - PlayerFormRules.MINI_MARGIN_DP, right.xDp, 0.01f)
        assertEquals(100f, right.yDp, 0.01f)
        // 底栏避让：吸附 y 不压进底栏区。
        val aboveBar = PlayerFormRules.snapMini(300f, 700f, size, 400f, 800f,
            bottomInsetDp = 96f)
        assertEquals(800f - 320f - PlayerFormRules.MINI_MARGIN_DP - 96f,
            aboveBar.yDp, 0.01f)
        // 拖拽中不许探出屏外。
        val dragged = PlayerFormRules.clampMiniDrag(-50f, 900f, size, 400f, 800f)
        assertEquals(0f, dragged.xDp, 0.01f)
        assertEquals(480f, dragged.yDp, 0.01f)
    }

    @Test fun `mini session action syncs episode and clears on replace`() {
        assertEquals(MiniSessionAction.SYNC_EPISODE,
            PlayerFormRules.miniSessionAction("s1", "v1", "s1", "v1"))
        assertEquals(MiniSessionAction.CLEAR,
            PlayerFormRules.miniSessionAction("s1", "v1", null, null))
        assertEquals(MiniSessionAction.CLEAR,
            PlayerFormRules.miniSessionAction("s1", "v1", "s1", "v2"))
        assertEquals(MiniSessionAction.CLEAR,
            PlayerFormRules.miniSessionAction("s1", "v1", "s2", "v1"))
    }
}
