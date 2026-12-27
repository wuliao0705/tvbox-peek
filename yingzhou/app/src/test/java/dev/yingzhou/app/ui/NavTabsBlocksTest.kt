package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 底栏七键 + 功能启用开关：五专区可停用摘键，主页/设置恒在。 */
class NavTabsBlocksTest {

    @Test fun fixedSevenKeysInOrder() {
        assertEquals(
            listOf("home", "reading", "live", "music", "drama", "haikuo", "settings"),
            NavTabs.ALL)
        assertEquals(NavTabs.ALL, NavTabs.visible(emptySet()))
        assertEquals("主页", NavTabs.LABELS["home"])
        assertEquals("阅读", NavTabs.LABELS["reading"])
        assertEquals("导入源", NavTabs.LABELS["drama"])
    }

    @Test fun enableSwitchesHideZonesHomeSettingsStay() {
        assertEquals(listOf("reading", "live", "music", "drama", "haikuo"), NavTabs.HIDEABLE)
        // 停用摘键、顺序不变；全停只剩主页/设置。
        assertEquals(listOf("home", "reading", "music", "drama", "haikuo", "settings"),
            NavTabs.visible(setOf("live")))
        assertEquals(listOf("home", "settings"),
            NavTabs.visible(setOf("reading", "live", "music", "drama", "haikuo")))
        // 主页/设置/未知 key 混进停用集一律剔除，停不掉。
        assertEquals(setOf("live"),
            NavTabs.parseHidden("live,home,settings,recommend"))
        assertEquals("live,music", NavTabs.encodeHidden(setOf("music", "live", "home")))
        // 开关上线前存量不复活；v2 后亲手停用的原样读回。
        assertEquals(emptySet<String>(),
            NavTabs.migratedHidden(false, "reading,live"))
        assertEquals(setOf("live"), NavTabs.migratedHidden(true, "live"))
        // 选中被停用回主页；可见清单内索引对位。
        assertEquals("home", NavTabs.resolveSelected("live", setOf("live")))
        assertEquals(2, NavTabs.selectedIndex("music", setOf("live")))
        assertEquals(0, NavTabs.selectedIndex("live", setOf("live")))
        assertFalse("recommend" in NavTabs.ALL)
    }

    @Test fun middleKeysFreeOrderHomeSettingsFixed() {
        val order = listOf("haikuo", "music", "reading", "drama", "live")
        assertEquals(listOf("home") + order + listOf("settings"),
            NavTabs.visible(emptySet(), order))
        // 停用摘键后其余中间键顺序保留，主页首、设置尾不变。
        assertEquals(listOf("home", "haikuo", "reading", "drama", "live", "settings"),
            NavTabs.visible(setOf("music"), order))
        assertEquals(1, NavTabs.selectedIndex("haikuo", emptySet(), order))
        assertEquals(6, NavTabs.selectedIndex("settings", emptySet(), order))
        // 脏数据归一：主页/设置/未知/重复剔除，缺失按默认补齐。
        assertEquals(listOf("music", "reading", "live", "drama", "haikuo"),
            NavTabs.normalizeOrder(listOf("home", "music", "music", "settings", "x")))
        assertEquals(NavTabs.HIDEABLE, NavTabs.parseOrder(""))
        assertEquals("music,reading,live,drama,haikuo",
            NavTabs.encodeOrder(listOf("music")))
        // 上移/下移与越界。
        assertEquals(listOf("live", "reading", "music", "drama", "haikuo"),
            NavTabs.move(NavTabs.HIDEABLE, "live", -1))
        assertEquals(NavTabs.HIDEABLE, NavTabs.move(NavTabs.HIDEABLE, "reading", -1))
        assertEquals(NavTabs.HIDEABLE, NavTabs.move(NavTabs.HIDEABLE, "haikuo", 1))
    }

    @Test fun eachKeyDestinationAndNoDoubleBar() {
        // 七键逐键去向：主页/设置根页、阅读 Archive 本体、
        // 直播/音乐/导入源/海阔各自新界面（专区底栏接替根栏）。
        assertEquals(NavTabs.Destination.ROOT_PAGE, NavTabs.destination("home"))
        assertEquals(NavTabs.Destination.ROOT_PAGE, NavTabs.destination("settings"))
        assertEquals(NavTabs.Destination.ARCHIVE_READING, NavTabs.destination("reading"))
        for (key in listOf("live", "music", "drama", "haikuo"))
            assertEquals(NavTabs.Destination.ZONE_PAGE, NavTabs.destination(key))
        // 根七键只在主页/设置渲染，进专区不叠双底栏。
        assertTrue(NavTabs.rootBarVisible("home"))
        assertTrue(NavTabs.rootBarVisible("settings"))
        for (key in listOf("reading", "live", "music", "drama", "haikuo"))
            assertFalse(NavTabs.rootBarVisible(key))
        // 选中索引与七键顺序对位，未知 key 回主页位。
        assertEquals(0, NavTabs.selectedIndex("home"))
        assertEquals(1, NavTabs.selectedIndex("reading"))
        assertEquals(2, NavTabs.selectedIndex("live"))
        assertEquals(3, NavTabs.selectedIndex("music"))
        assertEquals(4, NavTabs.selectedIndex("drama"))
        assertEquals(5, NavTabs.selectedIndex("haikuo"))
        assertEquals(6, NavTabs.selectedIndex("settings"))
        assertEquals(0, NavTabs.selectedIndex("html"))
    }
}
