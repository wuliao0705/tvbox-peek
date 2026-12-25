package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 优化55 路C 播放界面横竖屏：顶栏序/四宫格/手势带/动效令牌。
 * 选集恒顶栏右上角；切换播放源/更多/播放信息不显示在顶右。
 */
class PlayerStage55RulesTest {

    private fun entry(id: String) =
        PlayerFunctionLayoutRules.entries.first { it.id == id }

    @Test fun `top right episodes only kernel info more elsewhere`() {
        // 哥哥 2026-12-26：选集移到右上角恒定；切换播放源/更多/
        // 播放信息不显示在这，更多在底边、内核与播放信息在面板内。
        for (landscape in listOf(false, true)) {
            assertEquals(listOf("episodes"),
                PlayerFunctionLayoutRules.topRightKeys(landscape))
            assertFalse(PlayerFunctionLayoutRules.topRightKeys(landscape)
                .any { it.contains("danmaku") || it == "kernel-switch" ||
                    it == "playback-info" || it == "function-panel-entry" })
        }
        val danmaku = entry("danmaku-toggle")
        assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_QUICK, danmaku.portraitZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_QUICK, danmaku.landscapeZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.TOP_RIGHT,
            entry("episodes").portraitZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.TOP_RIGHT,
            entry("episodes").landscapeZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.BOTTOM_ACTION,
            entry("function-panel-entry").portraitZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.BOTTOM_ACTION,
            entry("function-panel-entry").landscapeZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_GROUP,
            entry("kernel-switch").portraitZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_QUICK,
            entry("playback-info").portraitZone)
        assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_GROUP,
            entry("subtitle-toggle").portraitZone)
        assertFalse(entry("lock-controls").portraitZone ==
            PlayerFunctionLayoutRules.Zone.TOP_RIGHT)
    }

    @Test fun `quick tiles two by two fixed order both orientations`() {
        assertEquals(listOf("speed", "ratio", "danmaku-toggle", "timer"),
            PlayerFunctionLayoutRules.quickTileOrder)
        // 四宫格除倍速（行动行亦有显面键）外恒面板首屏落位。
        for (id in listOf("ratio", "danmaku-toggle", "timer")) {
            assertEquals(PlayerFunctionLayoutRules.Tier.MID, entry(id).tier)
            assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_QUICK,
                entry(id).portraitZone)
            assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_QUICK,
                entry(id).landscapeZone)
        }
        // 三快捷槽位恒定：无画中画只少一项、槽位不缩。
        assertEquals(3, PlayerFunctionLayoutRules.SHORTCUT_SLOTS)
        assertEquals(listOf("reload", "playback-info", "picture-in-picture"),
            PlayerFunctionLayoutRules.shortcutOrder(true))
        assertEquals(listOf("reload", "playback-info"),
            PlayerFunctionLayoutRules.shortcutOrder(false))
        // 横屏宫格间距收一档（高度稀缺），触控下限不破。
        val pt = PlayerFunctionLayoutRules.panelMetrics(false)
        val ls = PlayerFunctionLayoutRules.panelMetrics(true)
        assertTrue(ls.tileGap < pt.tileGap)
        assertTrue(ls.segmentedMinHeight >= 44 && pt.segmentedMinHeight >= 44)
    }

    @Test fun `center and action key order stable across orientations`() {
        assertEquals(listOf("prev-episode", "play-pause", "next-episode"),
            PlayerControlsRules.centerKeyOrder)
        assertEquals(listOf("speed", "more", "fullscreen"),
            PlayerControlsRules.actionKeyOrder)
        // 中央三键同等小盘（哥哥 2026-12-26 不能一大一小），触控≥48。
        for (mode in PlayerControlsRules.Mode.values()) {
            val m = PlayerControlsRules.metrics(mode)
            assertEquals(m.playDisc, m.skipTarget)
            assertEquals(PlayerControlsRules.centerDiscDp(mode, true),
                PlayerControlsRules.centerDiscDp(mode, false))
            assertTrue(m.skipTarget >= 48 && m.actionRowHeight >= 48)
        }
    }

    @Test fun `kernel icon yields width to title on narrow portrait`() {
        assertFalse(PlayerControlsRules.kernelShowsIcon(
            PlayerControlsRules.Mode.PORTRAIT, 360f))
        assertFalse(PlayerControlsRules.kernelShowsIcon(
            PlayerControlsRules.Mode.COMPACT, 360f))
        assertTrue(PlayerControlsRules.kernelShowsIcon(
            PlayerControlsRules.Mode.PORTRAIT, 400f))
        // 横屏全屏恒图标+内核名。
        assertTrue(PlayerControlsRules.kernelShowsIcon(
            PlayerControlsRules.Mode.FULLSCREEN, 640f))
    }

    @Test fun `gesture bands exclude chrome only while controls visible`() {
        val fs = PlayerControlsRules.Mode.FULLSCREEN
        // 全屏 360dp 高：顶栏 56、底带 48+52+8=108。
        assertFalse(PlayerControlsRules.gestureStartAllowed(
            20f, 360f, fs, controlsVisible = true, locked = false))
        assertTrue(PlayerControlsRules.gestureStartAllowed(
            180f, 360f, fs, controlsVisible = true, locked = false))
        assertFalse(PlayerControlsRules.gestureStartAllowed(
            340f, 360f, fs, controlsVisible = true, locked = false))
        // 控件隐藏时全屏手势区（沉浸态熟悉手感不变）。
        assertTrue(PlayerControlsRules.gestureStartAllowed(
            20f, 360f, fs, controlsVisible = false, locked = false))
        assertTrue(PlayerControlsRules.gestureStartAllowed(
            340f, 360f, fs, controlsVisible = false, locked = false))
        // 锁定恒不启动；高度太矮不设禁区免手势无处下手。
        assertFalse(PlayerControlsRules.gestureStartAllowed(
            180f, 360f, fs, controlsVisible = false, locked = true))
        assertTrue(PlayerControlsRules.gestureStartAllowed(
            10f, 180f, PlayerControlsRules.Mode.COMPACT,
            controlsVisible = true, locked = false))
    }

    @Test fun `motion tokens enter slower than exit spatial overshoot only`() {
        assertTrue(PlayerControlsRules.CHROME_ENTER_MS >
            PlayerControlsRules.CHROME_EXIT_MS)
        assertTrue(PlayerFunctionLayoutRules.EDITOR_ENTER_MS >
            PlayerFunctionLayoutRules.EDITOR_EXIT_MS)
        // 空间 spring 阻尼 <1 轻微过冲；时长都在克制区间不拖沓。
        assertTrue(PlayerControlsRules.CHROME_SPRING_DAMPING in 0.7f..0.99f)
        assertTrue(PlayerFunctionLayoutRules.PANEL_SPRING_DAMPING in 0.7f..0.99f)
        assertTrue(PlayerFunctionLayoutRules.PANEL_ENTER_MS in 160..280)
        assertTrue(PlayerControlsRules.CHROME_ENTER_MS in 120..240)
        // 面板滑入方向与贴边一致：竖屏自下、横屏自右。
        assertEquals(PlayerFunctionLayoutRules.PanelEnterFrom.BOTTOM,
            PlayerFunctionLayoutRules.panelEnterFrom(false))
        assertEquals(PlayerFunctionLayoutRules.PanelEnterFrom.RIGHT,
            PlayerFunctionLayoutRules.panelEnterFrom(true))
        // 控件上移量封顶，不整层大滑。
        assertEquals(15f, PlayerControlsRules.chromeSlideOffsetDp(360f), 0.1f)
        assertEquals(28f, PlayerControlsRules.chromeSlideOffsetDp(1200f), 0.1f)
        assertEquals(0f, PlayerControlsRules.chromeSlideOffsetDp(0f), 0.1f)
    }

    @Test fun `seek thumb and track grow while dragging`() {
        assertTrue(PlayerControlsRules.seekThumbDp(true) >
            PlayerControlsRules.seekThumbDp(false))
        assertTrue(PlayerControlsRules.seekTrackDp(true) >
            PlayerControlsRules.seekTrackDp(false))
        assertEquals(14, PlayerControlsRules.seekThumbDp(false))
        assertEquals(18, PlayerControlsRules.seekThumbDp(true))
    }
}
