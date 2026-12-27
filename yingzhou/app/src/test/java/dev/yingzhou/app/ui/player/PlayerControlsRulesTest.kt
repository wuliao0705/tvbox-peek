package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化41 视频区控件纯规则：档位/尺寸预算/时间文案/强调色提亮。 */
class PlayerControlsRulesTest {

    @Test fun `mode by fullscreen and available height`() {
        assertEquals(PlayerControlsRules.Mode.FULLSCREEN,
            PlayerControlsRules.mode(fullscreen = true, availableHeightDp = 200f))
        assertEquals(PlayerControlsRules.Mode.COMPACT,
            PlayerControlsRules.mode(fullscreen = false, availableHeightDp = 210f))
        assertEquals(PlayerControlsRules.Mode.COMPACT,
            PlayerControlsRules.mode(fullscreen = false, availableHeightDp = 299f))
        assertEquals(PlayerControlsRules.Mode.PORTRAIT,
            PlayerControlsRules.mode(fullscreen = false, availableHeightDp = 300f))
        assertEquals(PlayerControlsRules.Mode.PORTRAIT,
            PlayerControlsRules.mode(fullscreen = false, availableHeightDp = 600f))
    }

    @Test fun `metrics keep touch targets and hierarchy`() {
        for (mode in PlayerControlsRules.Mode.values()) {
            val m = PlayerControlsRules.metrics(mode)
            // 行动行触控不低于 48dp；上下集热区恒 ≥56dp（优化58 路3）。
            assertTrue(m.actionRowHeight >= 48)
            assertTrue(m.skipTarget >= 48)
            assertTrue(m.playDisc >= 48)
            // 中央三键同等小尺寸，图标一致，触控热区保留。
            assertEquals(m.playDisc, m.skipTarget)
            assertEquals(m.playIcon, m.skipIcon)
            assertEquals(PlayerControlsRules.centerDiscDp(mode, true), PlayerControlsRules.centerDiscDp(mode, false))
            // 压暗带只盖上下带，不糊画面中央：顶带小于底带且有上限。
            assertTrue(m.scrimTop < m.scrimBottom)
            assertTrue(m.scrimTop <= 96)
        }
        // 全屏比竖屏更松：边距、中央间距、标题都放大。
        val fs = PlayerControlsRules.metrics(PlayerControlsRules.Mode.FULLSCREEN)
        val pt = PlayerControlsRules.metrics(PlayerControlsRules.Mode.PORTRAIT)
        val cp = PlayerControlsRules.metrics(PlayerControlsRules.Mode.COMPACT)
        assertTrue(fs.horizontalPadding > pt.horizontalPadding)
        assertTrue(fs.centerGap > pt.centerGap)
        assertTrue(cp.chromeHeight < pt.chromeHeight)
        assertTrue(pt.chromeHeight < fs.chromeHeight)
    }

    @Test fun `compact chrome fits small portrait without overlap`() {
        assertFalse(PlayerControlsRules.showBadgeRow(PlayerControlsRules.Mode.COMPACT))
        assertTrue(PlayerControlsRules.showBadgeRow(PlayerControlsRules.Mode.FULLSCREEN))
        assertTrue(PlayerControlsRules.compactChromeVisualHeight() <= 202)
        assertEquals(36, PlayerControlsRules.centerDiscDp(PlayerControlsRules.Mode.COMPACT, true))
        assertEquals(36, PlayerControlsRules.centerDiscDp(PlayerControlsRules.Mode.COMPACT, false))
    }

    @Test fun `progress fraction and seek position clamp`() {
        assertEquals(0.5f, PlayerControlsRules.progressFraction(30_000, 60_000), 0.001f)
        assertEquals(0f, PlayerControlsRules.progressFraction(30_000, 0), 0.001f)
        assertEquals(1f, PlayerControlsRules.progressFraction(90_000, 60_000), 0.001f)
        assertEquals(0f, PlayerControlsRules.progressFraction(-5_000, 60_000), 0.001f)
        assertEquals(30_000L, PlayerControlsRules.seekPosition(0.5f, 60_000))
        assertEquals(60_000L, PlayerControlsRules.seekPosition(2f, 60_000))
        assertEquals(0L, PlayerControlsRules.seekPosition(-1f, 60_000))
        assertEquals(0L, PlayerControlsRules.seekPosition(0.5f, 0))
    }

    @Test fun `time pair hides unknown duration`() {
        val fmt = { ms: Long -> "${ms / 1000}s" }
        assertEquals("30s / 60s", PlayerControlsRules.timePairLabel(30_000, 60_000, fmt))
        // 直播/未就绪总长未知：只显已播，不编造总长。
        assertEquals("30s", PlayerControlsRules.timePairLabel(30_000, 0, fmt))
    }

    @Test fun `seek delta label seconds then minutes`() {
        assertEquals("", PlayerControlsRules.seekDeltaLabel(0))
        assertEquals("", PlayerControlsRules.seekDeltaLabel(400))
        assertEquals("+10秒", PlayerControlsRules.seekDeltaLabel(10_000))
        assertEquals("-10秒", PlayerControlsRules.seekDeltaLabel(-10_000))
        assertEquals("+1:05", PlayerControlsRules.seekDeltaLabel(65_000))
        assertEquals("-2:00", PlayerControlsRules.seekDeltaLabel(-120_000))
    }

    @Test fun `meta lines drop blank parts`() {
        assertEquals("第12集  ·  1920 × 1080",
            PlayerControlsRules.metaLine("第12集", "1920 × 1080"))
        assertEquals("第12集", PlayerControlsRules.metaLine("第12集", ""))
        assertEquals("", PlayerControlsRules.metaLine(null, " "))
        assertEquals("21:30  ·  86%",
            PlayerControlsRules.clockBatteryLine("21:30", "86%"))
        assertEquals("", PlayerControlsRules.clockBatteryLine("", ""))
    }

    @Test fun `speed active only off 1x`() {
        assertFalse(PlayerControlsRules.speedActive(1f))
        assertTrue(PlayerControlsRules.speedActive(1.5f))
        assertTrue(PlayerControlsRules.speedActive(0.75f))
        assertFalse(PlayerControlsRules.speedActive(Float.NaN))
    }

    @Test fun `buffered fraction never behind played`() {
        assertEquals(0.8f, PlayerControlsRules.bufferedFraction(48_000, 60_000, 0.5f), 0.001f)
        // 缓冲读数异常小于已播时钳到已播，不出现缓冲段倒退。
        assertEquals(0.5f, PlayerControlsRules.bufferedFraction(10_000, 60_000, 0.5f), 0.001f)
        assertEquals(0f, PlayerControlsRules.bufferedFraction(48_000, 0, 0f), 0.001f)
        assertEquals(1f, PlayerControlsRules.bufferedFraction(90_000, 60_000, 0.5f), 0.001f)
    }

    @Test fun `remaining label and per-mode chrome`() {
        val fmt = { ms: Long -> "${ms / 1000}s" }
        assertEquals("-30s", PlayerControlsRules.remainingLabel(30_000, 60_000, fmt))
        assertEquals("-0s", PlayerControlsRules.remainingLabel(70_000, 60_000, fmt))
        assertEquals("", PlayerControlsRules.remainingLabel(30_000, 0, fmt))
        // 时钟电量只全屏；剩余时长紧凑档隐藏保拖动行程。
        assertTrue(PlayerControlsRules.showClockBattery(PlayerControlsRules.Mode.FULLSCREEN))
        assertFalse(PlayerControlsRules.showClockBattery(PlayerControlsRules.Mode.PORTRAIT))
        assertFalse(PlayerControlsRules.showRemaining(PlayerControlsRules.Mode.COMPACT))
        assertTrue(PlayerControlsRules.showRemaining(PlayerControlsRules.Mode.PORTRAIT))
    }

    @Test fun `double tap accumulates same side within window`() {
        assertEquals(10, PlayerControlsRules.accumulatedDoubleTapSeconds(0, 0, 1, 0))
        assertEquals(20, PlayerControlsRules.accumulatedDoubleTapSeconds(1, 10, 1, 500))
        assertEquals(30, PlayerControlsRules.accumulatedDoubleTapSeconds(1, 20, 1, 900))
        // 换侧或超时重置；累加封顶 90 秒。
        assertEquals(10, PlayerControlsRules.accumulatedDoubleTapSeconds(1, 30, -1, 300))
        assertEquals(10, PlayerControlsRules.accumulatedDoubleTapSeconds(1, 30, 1, 901))
        assertEquals(90, PlayerControlsRules.accumulatedDoubleTapSeconds(1, 90, 1, 300))
    }

    @Test fun `double tap delta clamps at edges and label is honest`() {
        assertEquals(10_000L, PlayerControlsRules.actualDoubleTapDeltaMs(30_000, 60_000, 1, 10))
        assertEquals(3_000L, PlayerControlsRules.actualDoubleTapDeltaMs(57_000, 60_000, 1, 10))
        assertEquals(-4_000L, PlayerControlsRules.actualDoubleTapDeltaMs(4_000, 60_000, -1, 10))
        assertEquals("快进 20 秒 »", PlayerControlsRules.doubleTapHintLabel(1, 20_000))
        assertEquals("« 快退 3 秒", PlayerControlsRules.doubleTapHintLabel(-1, -3_000))
    }

    @Test fun `swipe seek scales with duration and clamps`() {
        assertEquals(30, PlayerControlsRules.swipeFullWidthSeconds(4 * 60_000L))
        assertEquals(120, PlayerControlsRules.swipeFullWidthSeconds(20 * 60_000L))
        assertEquals(300, PlayerControlsRules.swipeFullWidthSeconds(90 * 60_000L))
        assertEquals(600, PlayerControlsRules.swipeFullWidthSeconds(3 * 60 * 60_000L))
        // 20 分钟片横滑半屏 = +60 秒；越界钳到片头片尾。
        assertEquals(90_000L, PlayerControlsRules.swipeSeekTargetMs(30_000, 0.5f, 20 * 60_000L))
        assertEquals(0L, PlayerControlsRules.swipeSeekTargetMs(30_000, -1f, 20 * 60_000L))
        assertEquals(20 * 60_000L,
            PlayerControlsRules.swipeSeekTargetMs(30_000, 5f, 20 * 60_000L))
        assertEquals(30_000L, PlayerControlsRules.swipeSeekTargetMs(30_000, 0.5f, 0))
    }

    @Test fun `preview bubble center clamps and auto hide rhythm`() {
        assertEquals(0.14f, PlayerControlsRules.previewBubbleCenterFraction(0f), 0.001f)
        assertEquals(0.5f, PlayerControlsRules.previewBubbleCenterFraction(0.5f), 0.001f)
        assertEquals(0.86f, PlayerControlsRules.previewBubbleCenterFraction(1f), 0.001f)
        // 优化58 路3 分场景：播放 4 秒、暂停 8 秒隐藏。
        assertEquals(4000L, PlayerControlsRules.autoHideDelayMs(
            playing = true, dragging = false, swipeSeeking = false, boosting = false))
        assertEquals(8000L, PlayerControlsRules.autoHideDelayMs(false, false, false, false))
        // 拖动/横滑/加速中常显。
        assertEquals(-1L, PlayerControlsRules.autoHideDelayMs(true, true, false, false))
        assertEquals(-1L, PlayerControlsRules.autoHideDelayMs(true, false, true, false))
        assertEquals(-1L, PlayerControlsRules.autoHideDelayMs(true, false, false, true))
    }

    @Test fun `boost only when faster than current`() {
        assertTrue(PlayerControlsRules.boostEffective(2f, 1f))
        assertFalse(PlayerControlsRules.boostEffective(1.5f, 2f))
        assertFalse(PlayerControlsRules.boostEffective(2f, 2f))
        assertFalse(PlayerControlsRules.boostEffective(Float.NaN, 1f))
    }

    @Test fun `accent lighten by luminance`() {
        // 日间深色 primary 提亮多，夜间亮色不混白。
        assertEquals(0.55f, PlayerControlsRules.accentLightenFraction(0.05f), 0.001f)
        assertEquals(0.40f, PlayerControlsRules.accentLightenFraction(0.20f), 0.001f)
        assertEquals(0.20f, PlayerControlsRules.accentLightenFraction(0.30f), 0.001f)
        assertEquals(0f, PlayerControlsRules.accentLightenFraction(0.60f), 0.001f)
    }

    @Test fun `landscape edge key layout more top right episodes bottom left`() {
        // 更多恒右上角、选集恒左下角（哥哥 2026-12-26 定）。
        assertEquals(listOf("more"),
            PlayerControlsRules.topRightKeyOrder)
        assertEquals(
            listOf("episodes", "seek-back-10", "seek-forward-10",
                "danmaku", "subtitle", "timer", "speed", "exit-fullscreen"),
            PlayerControlsRules.fullscreenBottomKeyOrder)
        assertEquals(4, PlayerControlsRules.FULLSCREEN_BOTTOM_LEFT_KEYS)
        val fs = PlayerControlsRules.planeKeys(true)
        assertEquals(fs.size, fs.toSet().size)
        assertTrue(fs.containsAll(listOf("danmaku",
            "ratio", "lock-controls", "more")))
        // 横屏底边补字幕/定时真键；竖屏不摆、收进更多面板。
        assertTrue(fs.contains("timer"))
        assertTrue(fs.contains("subtitle"))
        assertFalse(PlayerControlsRules.planeKeys(false).contains("timer"))
        assertFalse(PlayerControlsRules.planeKeys(false).contains("subtitle"))
        assertFalse(PlayerControlsRules.planeKeys(false).contains("ratio"))
        assertFalse(PlayerControlsRules.planeKeys(false).contains("lock-controls"))
        assertFalse(fs.contains("audio-track"))
        assertFalse(PlayerControlsRules.fullscreenBottomKeyOrder.contains("more"))
        assertFalse(fs.contains("kernel-switch"))
        assertFalse(fs.contains("playback-info"))
        assertTrue(fs.contains("episodes"))
        assertEquals(listOf("back", "more", "episodes", "seek-back-10",
            "seek-forward-10", "danmaku", "speed", "fullscreen"),
            PlayerControlsRules.planeKeys(false))
        assertTrue(PlayerControlsRules.planeKeys(false).contains("danmaku"))
        // 横屏边距贴最边上（4），仍宽于竖屏（2）。
        val f = PlayerControlsRules.metrics(PlayerControlsRules.Mode.FULLSCREEN)
        assertEquals(4, f.horizontalPadding)
        assertEquals(44, PlayerControlsRules.centerDiscDp(
            PlayerControlsRules.Mode.FULLSCREEN, true))
        assertEquals(44, PlayerControlsRules.centerDiscDp(
            PlayerControlsRules.Mode.FULLSCREEN, false))
    }

    @Test fun `compact spec caps feedback badge and icon sizes`() {
        // 2026-12-25 全页设计升级：反馈气泡不超 titleLarge 档、徽章与角标同档、
        // 顶栏/行动行图标只用 22/20 两档，三档行动图标统一不再 21 漂移。
        assertEquals(17, PlayerControlsRules.FEEDBACK_SP)
        assertEquals(15, PlayerControlsRules.SEEK_HINT_SP)
        assertEquals(18, PlayerControlsRules.BADGE_HEIGHT_DP)
        assertEquals(10, PlayerControlsRules.BADGE_SP)
        assertEquals(22, PlayerControlsRules.TOP_ICON_DP)
        for (mode in PlayerControlsRules.Mode.values()) {
            val m = PlayerControlsRules.metrics(mode)
            assertEquals(20, m.actionIcon)
            assertEquals(13, m.actionLabelSp)
            assertTrue(m.titleSp <= 17)
        }
        assertEquals(28, PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.FULLSCREEN).centerGap)
    }

    @Test fun `kernel dropdown stays small anchored filter`() {
        // 哥哥 2026-12-26：点内核名只弹小下拉不跳页，比参考再小。
        assertEquals(148, PlayerControlsRules.KERNEL_DROPDOWN_WIDTH_DP)
        assertEquals(40, PlayerControlsRules.KERNEL_DROPDOWN_ITEM_DP)
        assertEquals(13, PlayerControlsRules.KERNEL_DROPDOWN_SP)
        // 四档总高不超 180dp，不遮画面中央。
        assertTrue(PlayerControlsRules.KERNEL_DROPDOWN_ITEM_DP * 4 <= 180)
    }

    @Test fun `narrow portrait episode dock label compacts`() {
        assertTrue(PlayerControlsRules.compactEpisodeDockLabel(360f, false))
        assertFalse(PlayerControlsRules.compactEpisodeDockLabel(480f, false))
        assertFalse(PlayerControlsRules.compactEpisodeDockLabel(360f, true))
    }
}
