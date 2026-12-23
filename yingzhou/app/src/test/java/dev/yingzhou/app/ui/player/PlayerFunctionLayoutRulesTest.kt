package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化52 播放功能布局规范：分层/横竖屏尺寸/触控下限。 */
class PlayerFunctionLayoutRulesTest {

    @Test fun `surface keys within cap both orientations`() {
        assertTrue(PlayerFunctionLayoutRules.surfaceKeyCount(false) <=
            PlayerFunctionLayoutRules.MAX_SURFACE_KEYS_PORTRAIT)
        assertTrue(PlayerFunctionLayoutRules.surfaceKeyCount(true) <=
            PlayerFunctionLayoutRules.MAX_SURFACE_KEYS_LANDSCAPE)
        // 横屏只多锁定一键，其余显面构成一致。
        assertEquals(PlayerFunctionLayoutRules.surfaceKeyCount(false) + 1,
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
        assertTrue(ls.tileMinHeight < pt.tileMinHeight)
        assertTrue(ls.shortcutMinHeight < pt.shortcutMinHeight)
        assertTrue(ls.rowMinHeight < pt.rowMinHeight)
        assertTrue(ls.sectionGap < pt.sectionGap)
        for (m in listOf(pt, ls)) {
            assertTrue(m.segmentedMinHeight >= 48)
            assertTrue(m.rowMinHeight >= 48)
            assertTrue(m.tileMinHeight >= 48)
            assertTrue(m.shortcutMinHeight >= 48)
        }
    }

    @Test fun `landscape panel width capped and floored`() {
        assertEquals(400f, PlayerFunctionLayoutRules.landscapePanelWidthDp(1200f), 0.1f)
        assertEquals(368f, PlayerFunctionLayoutRules.landscapePanelWidthDp(800f), 0.1f)
        assertEquals(300f, PlayerFunctionLayoutRules.landscapePanelWidthDp(560f), 0.1f)
    }

    @Test fun `controls progress row touch height by orientation`() {
        assertTrue(PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.COMPACT).progressRowHeight >= 44)
        assertTrue(PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.PORTRAIT).progressRowHeight >= 48)
        assertTrue(PlayerControlsRules.metrics(
            PlayerControlsRules.Mode.FULLSCREEN).progressRowHeight >= 48)
    }
}
