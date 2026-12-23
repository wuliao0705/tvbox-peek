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
            // 行动行与上下集触控目标不低于 48dp，拇指可达。
            assertTrue(m.actionRowHeight >= 48)
            assertTrue(m.skipTarget >= 48)
            // 播放键恒为中央最大件，上下集图标保持大图标不缩水。
            assertTrue(m.playDisc > m.skipTarget)
            assertTrue(m.skipIcon >= 30)
            assertTrue(m.playIcon > m.skipIcon || mode == PlayerControlsRules.Mode.COMPACT)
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

    @Test fun `accent lighten by luminance`() {
        // 日间深色 primary 提亮多，夜间亮色不混白。
        assertEquals(0.55f, PlayerControlsRules.accentLightenFraction(0.05f), 0.001f)
        assertEquals(0.40f, PlayerControlsRules.accentLightenFraction(0.20f), 0.001f)
        assertEquals(0.20f, PlayerControlsRules.accentLightenFraction(0.30f), 0.001f)
        assertEquals(0f, PlayerControlsRules.accentLightenFraction(0.60f), 0.001f)
    }
}
