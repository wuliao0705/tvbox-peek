package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.YzGlassSpec

/** 优化52 播放功能布局规范：分层/横竖屏尺寸/触控下限。 */
class PlayerFunctionLayoutRulesTest {

    @Test fun `surface keys within cap both orientations`() {
        assertTrue(PlayerFunctionLayoutRules.surfaceKeyCount(false) <=
            PlayerFunctionLayoutRules.MAX_SURFACE_KEYS_PORTRAIT)
        assertTrue(PlayerFunctionLayoutRules.surfaceKeyCount(true) <=
            PlayerFunctionLayoutRules.MAX_SURFACE_KEYS_LANDSCAPE)
        // 优化58 路3：横屏多锁定、少重复返回，显面总数与竖屏一致。
        assertEquals(PlayerFunctionLayoutRules.surfaceKeyCount(false),
            PlayerFunctionLayoutRules.surfaceKeyCount(true))
    }

    @Test fun `tiers placed in their zones`() {
        for (e in PlayerFunctionLayoutRules.entries) {
            when (e.tier) {
                PlayerFunctionLayoutRules.Tier.HIGH ->
                    assertTrue(e.portraitZone != PlayerFunctionLayoutRules.Zone.PANEL_GROUP)
                PlayerFunctionLayoutRules.Tier.LOW -> {
                    assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_GROUP, e.portraitZone)
                    assertEquals(PlayerFunctionLayoutRules.Zone.PANEL_GROUP, e.landscapeZone)
                }
                PlayerFunctionLayoutRules.Tier.SETTINGS -> {
                    assertEquals(PlayerFunctionLayoutRules.Zone.SETTINGS_PAGE, e.portraitZone)
                    assertEquals(PlayerFunctionLayoutRules.Zone.SETTINGS_PAGE, e.landscapeZone)
                }
                PlayerFunctionLayoutRules.Tier.MID -> Unit
            }
            assertTrue("${e.id} touch", e.minTouchDp >= 44)
        }
        // id 唯一，不重复登记同一功能两处。
        val ids = PlayerFunctionLayoutRules.entries.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test fun `panel metrics landscape tighter but touch floor holds`() {
        val pt = PlayerFunctionLayoutRules.panelMetrics(false)
        val ls = PlayerFunctionLayoutRules.panelMetrics(true)
        // 页签分组紧凑口径：横屏各档都比竖屏收一档（含间距/边距），
        // 但下面触控下限 48 不破。
        assertTrue(ls.tileMinHeight <= pt.tileMinHeight)
        assertTrue(ls.shortcutMinHeight <= pt.shortcutMinHeight)
        assertTrue(ls.rowMinHeight <= pt.rowMinHeight)
        assertTrue(ls.sectionGap <= pt.sectionGap)
        assertTrue(ls.tileGap <= pt.tileGap)
        assertTrue(ls.horizontalPadding <= pt.horizontalPadding)
        for (m in listOf(pt, ls)) {
            assertTrue(m.segmentedMinHeight >= 38) // 视觉44，触控由 minimumInteractiveComponentSize 撑48
            assertTrue(m.rowMinHeight >= 46)
            assertTrue(m.tileMinHeight >= 48)
            assertTrue(m.shortcutMinHeight >= 48)
        }
    }

    @Test fun `landscape panel width capped and floored`() {
        assertEquals(360f, PlayerFunctionLayoutRules.landscapePanelWidthDp(1200f), 0.1f)
        assertEquals(336f, PlayerFunctionLayoutRules.landscapePanelWidthDp(800f), 0.1f)
        assertEquals(280f, PlayerFunctionLayoutRules.landscapePanelWidthDp(560f), 0.1f)
    }

    @Test fun `inner page specs keep touch floor and unified rows`() {
        val r = PlayerFunctionLayoutRules
        assertTrue(r.MIN_TOUCH_DP >= 48)
        assertTrue(r.SELECTION_ROW_MIN_HEIGHT >= r.MIN_TOUCH_DP)
        // pill 视觉紧凑（38）与触控下限（≥48）拆开：可点区由
        // minimumInteractiveComponentSize 撑到 PILL_TOUCH_MIN_HEIGHT，
        // 视觉高不许超过触控高、两类 pill 视觉同高不零碎。
        assertTrue(r.PILL_TOUCH_MIN_HEIGHT >= r.MIN_TOUCH_DP)
        assertTrue(r.SOURCE_PILL_MIN_HEIGHT <= r.PILL_TOUCH_MIN_HEIGHT)
        assertTrue(r.SEGMENT_PILL_MIN_HEIGHT <= r.PILL_TOUCH_MIN_HEIGHT)
        assertEquals(r.SOURCE_PILL_MIN_HEIGHT, r.SEGMENT_PILL_MIN_HEIGHT)
        assertTrue(r.EPISODE_CELL_MIN_HEIGHT >= r.MIN_TOUCH_DP)
        assertTrue(r.EPISODE_ROW_MIN_HEIGHT >= r.MIN_TOUCH_DP)
        // 单选行与集行同高，内页行高不零碎。
        assertEquals(r.SELECTION_ROW_MIN_HEIGHT, r.EPISODE_ROW_MIN_HEIGHT)
        // 遮罩压暗但不全黑；竖屏抽屉留画面可见。
        assertTrue(r.SCRIM_ALPHA in 0.3f..0.6f)
        assertTrue(r.PORTRAIT_EPISODE_SHEET_FRACTION in 0.6f..0.75f)
        assertTrue(r.PORTRAIT_PANEL_HEIGHT_FRACTION in 0.6f..0.75f)
        assertTrue(r.LANDSCAPE_PANEL_HEIGHT_FRACTION in 0.8f..0.92f)
        // 功能面板专用高比通用面板再收一档（哥哥：点更多过高）。
        assertTrue(r.FUNCTION_PANEL_PORTRAIT_FRACTION in 0.5f..0.62f)
        assertTrue(r.FUNCTION_PANEL_PORTRAIT_FRACTION <
            r.PORTRAIT_PANEL_HEIGHT_FRACTION)
        assertTrue(r.FUNCTION_PANEL_LANDSCAPE_FRACTION in 0.72f..0.84f)
        assertTrue(r.FUNCTION_PANEL_LANDSCAPE_FRACTION <
            r.LANDSCAPE_PANEL_HEIGHT_FRACTION)
        assertTrue(r.PORTRAIT_DETAIL_SHEET_FRACTION <
            r.PORTRAIT_DETAIL_SHEET_EXPANDED_FRACTION)
        assertTrue(r.PORTRAIT_DETAIL_SHEET_EXPANDED_FRACTION <= 0.82f)
    }

    @Test fun `landscape inner panels share one width rule`() {
        // 功能面板/设置弹窗/选集抽屉横屏同宽，不再三处三宽。
        for (w in listOf(560f, 800f, 1200f)) {
            assertEquals(PlayerFunctionLayoutRules.landscapePanelWidthDp(w),
                PlayerFunctionLayoutRules.landscapeInnerPanelWidthDp(w), 0.1f)
        }
        assertEquals(280f,
            PlayerFunctionLayoutRules.landscapeInnerPanelWidthDp(560f), 0.1f)
        assertEquals(360f,
            PlayerFunctionLayoutRules.landscapeInnerPanelWidthDp(1200f), 0.1f)
    }

    @Test fun `controls progress row touch height by orientation`() {
        assertTrue(PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.COMPACT).progressRowHeight >= 44)
        assertTrue(PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.PORTRAIT).progressRowHeight >= 48)
        assertTrue(PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.FULLSCREEN).progressRowHeight >= 48)
    }

    @Test fun `liquid glass spec compact margins`() {
        // 哥哥 2026-12-26：边距过远收近，面板12/区块8/chip6。
        assertEquals(12.dp, YzGlassSpec.panelPadding)
        assertEquals(8.dp, YzGlassSpec.sectionGap)
        assertEquals(6.dp, YzGlassSpec.chipGap)
        assertEquals(1.dp, YzGlassSpec.edgeWidth)
    }
}
