package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerInterfaceStyleRulesTest {

    @Test fun onlyImmersiveStyleRemains() {
        // 哥哥 2026-12-26 定：只留沉浸一种，页签式与切换功能删除。
        assertEquals(1, PlayerInterfaceStyle.entries.size)
        assertEquals(PlayerInterfaceStyle.IMMERSIVE, PlayerInterfaceStyleRules.DEFAULT)
    }

    @Test fun storedTabbedPreferenceForcedImmersive() {
        // 存量二式偏好一律强制沉浸，不再有入口切回去。
        listOf("TABBED", "tabbed", "style_two", "style2", "2", "二式",
            "IMMERSIVE", "一式", "1", "", "  ", "夜航版", null).forEach { stored ->
            assertEquals(PlayerInterfaceStyle.IMMERSIVE,
                PlayerInterfaceStyleRules.parse(stored))
        }
        assertEquals("IMMERSIVE",
            PlayerInterfaceStyleRules.storedValue(PlayerInterfaceStyle.IMMERSIVE))
    }

    @Test fun episodeSectionVisibility() {
        assertEquals(false, PlayerInterfaceStyleRules.episodeSectionVisible(1, 1))
        assertEquals(false, PlayerInterfaceStyleRules.episodeSectionVisible(0, 1))
        assertEquals(true, PlayerInterfaceStyleRules.episodeSectionVisible(24, 1))
        assertEquals(true, PlayerInterfaceStyleRules.episodeSectionVisible(1, 3))
        assertEquals(true, PlayerInterfaceStyleRules.episodeSectionVisible(0, 3))
    }

    @Test fun preservedSelectionOnlyClamps() {
        val counts = listOf(24, 12)
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(1, 11),
            PlayerInterfaceStyleRules.preservedSelection(1, 17, counts),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(0, 0),
            PlayerInterfaceStyleRules.preservedSelection(0, 0, counts),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(1, 11),
            PlayerInterfaceStyleRules.preservedSelection(9, 99, counts),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(0, 23),
            PlayerInterfaceStyleRules.preservedSelection(-1, 99, counts),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(1, 0),
            PlayerInterfaceStyleRules.preservedSelection(1, 5, listOf(10, 0)),
        )
        assertEquals(
            PlayerInterfaceStyleRules.PlaybackSelection(0, 0),
            PlayerInterfaceStyleRules.preservedSelection(3, 7, emptyList()),
        )
    }
}
