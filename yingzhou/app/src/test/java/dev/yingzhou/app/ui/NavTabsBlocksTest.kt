package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 区块显隐：直播升根区块后与音乐/HTML 同口径可隐藏启用，首页/设置常驻。 */
class NavTabsBlocksTest {

    @Test fun liveIsRootBlockAndHideable() {
        assertTrue("live" in NavTabs.ALL)
        assertTrue("live" in NavTabs.HIDEABLE)
        assertEquals("直播", NavTabs.LABELS["live"])
        assertFalse("live" in NavTabs.visible(setOf("live")))
        assertTrue("live" in NavTabs.visible(emptySet()))
        assertEquals("home", NavTabs.resolveSelected("live", setOf("live")))
    }

    @Test fun allZonesHideableHomeSettingsStay() {
        assertEquals(
            listOf("recommend", "drama", "live", "reading", "music", "html"),
            NavTabs.HIDEABLE)
        assertEquals(listOf("home", "settings"),
            NavTabs.visible(NavTabs.HIDEABLE.toSet()))
        assertEquals(setOf("live", "music", "html"),
            NavTabs.parseHidden("html,home,live,music,settings"))
        assertEquals("live,music,html",
            NavTabs.encodeHidden(setOf("html", "music", "live")))
    }

    @Test fun everyHideableHasLabelDescriptionIcon() {
        NavTabs.HIDEABLE.forEach { key ->
            assertTrue(key, !NavTabs.LABELS[key].isNullOrBlank())
            assertTrue(key, !NavTabs.DESCRIPTIONS[key].isNullOrBlank())
            assertTrue(key, !NavTabs.ICONS[key].isNullOrBlank())
        }
    }
}
