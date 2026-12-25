package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 删插件模式：底栏固定六键，存量隐藏偏好一律忽略。 */
class NavTabsBlocksTest {

    @Test fun fixedSixKeysInOrder() {
        assertEquals(
            listOf("home", "reading", "live", "music", "drama", "settings"),
            NavTabs.ALL)
        assertEquals(NavTabs.ALL, NavTabs.visible(emptySet()))
        assertEquals("主页", NavTabs.LABELS["home"])
        assertEquals("阅读", NavTabs.LABELS["reading"])
        assertEquals("导入源", NavTabs.LABELS["drama"])
    }

    @Test fun storedHiddenIgnoredNothingHideable() {
        assertTrue(NavTabs.HIDEABLE.isEmpty())
        assertEquals(NavTabs.ALL,
            NavTabs.visible(setOf("reading", "live", "music", "drama")))
        assertEquals(emptySet<String>(),
            NavTabs.parseHidden("reading,live,music,drama"))
        assertEquals("", NavTabs.encodeHidden(setOf("live", "music")))
        assertEquals(emptySet<String>(),
            NavTabs.migratedHidden(false, "recommend,live"))
        assertEquals("live", NavTabs.resolveSelected("live", setOf("live")))
        assertEquals("home", NavTabs.resolveSelected("html", emptySet()))
        assertFalse("recommend" in NavTabs.ALL)
    }

    @Test fun eachKeyDestinationAndNoDoubleBar() {
        // 六键逐键去向：主页/设置根页、阅读 Archive 本体、
        // 直播/音乐/导入源各自新界面（专区底栏接替根栏）。
        assertEquals(NavTabs.Destination.ROOT_PAGE, NavTabs.destination("home"))
        assertEquals(NavTabs.Destination.ROOT_PAGE, NavTabs.destination("settings"))
        assertEquals(NavTabs.Destination.ARCHIVE_READING, NavTabs.destination("reading"))
        for (key in listOf("live", "music", "drama"))
            assertEquals(NavTabs.Destination.ZONE_PAGE, NavTabs.destination(key))
        // 根六键只在主页/设置渲染，进专区不叠双底栏。
        assertTrue(NavTabs.rootBarVisible("home"))
        assertTrue(NavTabs.rootBarVisible("settings"))
        for (key in listOf("reading", "live", "music", "drama"))
            assertFalse(NavTabs.rootBarVisible(key))
        // 选中索引与六键顺序对位，未知 key 回主页位。
        assertEquals(0, NavTabs.selectedIndex("home"))
        assertEquals(1, NavTabs.selectedIndex("reading"))
        assertEquals(2, NavTabs.selectedIndex("live"))
        assertEquals(3, NavTabs.selectedIndex("music"))
        assertEquals(4, NavTabs.selectedIndex("drama"))
        assertEquals(5, NavTabs.selectedIndex("settings"))
        assertEquals(0, NavTabs.selectedIndex("html"))
    }
}
