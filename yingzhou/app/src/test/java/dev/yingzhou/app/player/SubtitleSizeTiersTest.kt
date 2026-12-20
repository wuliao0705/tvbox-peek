package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.PlaybackAdvancedOptions
import dev.yingzhou.app.player.advanced.SubtitleSizeTiers
import dev.yingzhou.app.ui.YzMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** xiugou-tv 思路两项：减少动画停首页自动轮播；字幕字号五档百分比。 */
class SubtitleSizeTiersTest {
    @Test fun tiersMapToSpAroundDefault18() {
        assertEquals(listOf(75, 100, 125, 150, 200), SubtitleSizeTiers.percents)
        assertEquals(13.5f, SubtitleSizeTiers.spFor(75), 0.001f)
        assertEquals(18f, SubtitleSizeTiers.spFor(100), 0.001f)
        assertEquals(22.5f, SubtitleSizeTiers.spFor(125), 0.001f)
        assertEquals(27f, SubtitleSizeTiers.spFor(150), 0.001f)
        assertEquals(36f, SubtitleSizeTiers.spFor(200), 0.001f)
        // 默认档与既有默认字号一致，恢复默认即回 100%。
        assertEquals(PlaybackAdvancedOptions().subtitleSizeSp,
            SubtitleSizeTiers.spFor(SubtitleSizeTiers.DEFAULT_PERCENT), 0.001f)
    }

    @Test fun percentForRoundTripsAndRejectsOffTier() {
        SubtitleSizeTiers.percents.forEach { percent ->
            assertEquals(percent, SubtitleSizeTiers.percentFor(SubtitleSizeTiers.spFor(percent)))
        }
        assertNull(SubtitleSizeTiers.percentFor(20f))
        assertEquals("125%", SubtitleSizeTiers.label(22.5f))
        assertEquals("20 sp", SubtitleSizeTiers.label(20f))
        assertEquals("13.5", SubtitleSizeTiers.spText(13.5f))
        // 未知百分比不产生档外怪值，回默认档。
        assertEquals(18f, SubtitleSizeTiers.spFor(999), 0.001f)
        // 五档都在既有 normalized 钳制范围内，应用时不被改写。
        SubtitleSizeTiers.percents.forEach { percent ->
            val sp = SubtitleSizeTiers.spFor(percent)
            assertEquals(sp, PlaybackAdvancedOptions(subtitleSizeSp = sp).normalized().subtitleSizeSp, 0.001f)
        }
    }

    @Test fun reducedMotionStopsCarouselAutoPlayOnly() {
        assertTrue(YzMotion.carouselAutoPlayAllowed(count = 6, reducedMotion = false))
        assertFalse(YzMotion.carouselAutoPlayAllowed(count = 6, reducedMotion = true))
        assertFalse(YzMotion.carouselAutoPlayAllowed(count = 1, reducedMotion = false))
        assertFalse(YzMotion.carouselAutoPlayAllowed(count = 0, reducedMotion = false))
        // 系统口径沿用既有：动画缩放 0（移除动画）才算减少动画，0.5x 不停。
        assertTrue(YzMotion.isReducedMotion(0f))
        assertFalse(YzMotion.isReducedMotion(0.5f))
    }
}
