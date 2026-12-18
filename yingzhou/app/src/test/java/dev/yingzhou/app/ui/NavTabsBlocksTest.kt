package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 区块显隐：直播升根区块后与音乐同口径可隐藏启用，首页/设置常驻。 */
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
            listOf("drama", "live", "reading", "music"),
            NavTabs.HIDEABLE)
        assertEquals(listOf("home", "settings"),
            NavTabs.visible(NavTabs.HIDEABLE.toSet()))
        // 旧偏好含已删的 html：归一化自动剔除，不崩不残留。
        assertEquals(setOf("live", "music"),
            NavTabs.parseHidden("html,home,live,music,settings"))
        assertEquals("live,music",
            NavTabs.encodeHidden(setOf("html", "music", "live")))
        assertFalse("html" in NavTabs.visible(emptySet()))
        assertEquals("home", NavTabs.resolveSelected("html", emptySet()))
    }

    @Test fun recommendBlockRemovedOldPrefsFiltered() {
        // 发现区块已删除：旧偏好含 recommend/discover 归一化剔除，不崩不残留。
        assertFalse("recommend" in NavTabs.ALL)
        assertFalse("recommend" in NavTabs.HIDEABLE)
        assertEquals(emptySet<String>(), NavTabs.migratedHidden(false, "recommend"))
        assertEquals(setOf("live"), NavTabs.migratedHidden(false, "recommend,live"))
        assertEquals(setOf("live"), NavTabs.parseHidden("discover,recommend,live"))
        assertFalse("recommend" in NavTabs.visible(emptySet()))
        assertEquals("home", NavTabs.resolveSelected("recommend", emptySet()))
    }

    @Test fun everyHideableHasLabelDescriptionIcon() {
        NavTabs.HIDEABLE.forEach { key ->
            assertTrue(key, !NavTabs.LABELS[key].isNullOrBlank())
            assertTrue(key, !NavTabs.DESCRIPTIONS[key].isNullOrBlank())
            assertTrue(key, !NavTabs.ICONS[key].isNullOrBlank())
        }
    }
}
