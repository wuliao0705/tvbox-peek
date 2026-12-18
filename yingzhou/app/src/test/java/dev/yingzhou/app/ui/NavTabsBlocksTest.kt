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

    @Test fun recommendHiddenByDefaultMigration() {
        // 无标记存量：一次性隐藏推荐，保留其他隐藏项
        assertEquals(setOf("recommend"), NavTabs.migratedHidden(false, ""))
        assertEquals(setOf("recommend", "live"), NavTabs.migratedHidden(false, "live"))
        // 带标记：手动启用推荐后不再迁回
        assertEquals(emptySet<String>(), NavTabs.migratedHidden(true, ""))
        assertEquals(setOf("live"), NavTabs.migratedHidden(true, "live"))
        assertFalse("recommend" in NavTabs.visible(NavTabs.migratedHidden(false, "")))
    }

    @Test fun everyHideableHasLabelDescriptionIcon() {
        NavTabs.HIDEABLE.forEach { key ->
            assertTrue(key, !NavTabs.LABELS[key].isNullOrBlank())
            assertTrue(key, !NavTabs.DESCRIPTIONS[key].isNullOrBlank())
            assertTrue(key, !NavTabs.ICONS[key].isNullOrBlank())
        }
    }
}
