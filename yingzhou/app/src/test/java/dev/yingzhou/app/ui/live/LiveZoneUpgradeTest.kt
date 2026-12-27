package dev.yingzhou.app.ui.live

import org.junit.Assert.*
import org.junit.Test

/** 直播区逐页升级纯规则。本机无 JDK，未运行。 */
class LiveZoneUpgradeTest {
    @Test fun categoryAndLines() {
        assertEquals("央视 16", LiveZoneUpgrade.categoryLabel("央视", 16))
        assertEquals("央视", LiveZoneUpgrade.categoryLabel("央视", 0))
        assertNull(LiveZoneUpgrade.lineActionLabel(1))
        assertEquals("3 线路", LiveZoneUpgrade.lineActionLabel(3))
    }
    @Test fun cardSectionsAndActions() {
        assertEquals(listOf("head", "now-next", "actions", "lines"),
            LiveZoneUpgrade.channelCardSections(true, 2, false))
        assertEquals(listOf("head", "no-epg", "actions"),
            LiveZoneUpgrade.channelCardSections(false, 1, false))
        assertEquals(listOf("remove", "programme", "lines"),
            LiveZoneUpgrade.channelCardActions(3, true))
    }
    @Test fun bannerAndProgramme() {
        assertEquals(listOf("play", "programme"),
            LiveZoneUpgrade.bannerActions(true, true, false))
        assertNull(LiveZoneUpgrade.programmeProgress(50, 100, 200))
        assertEquals(0.5f, LiveZoneUpgrade.programmeProgress(150, 100, 200)!!, 0.001f)
        assertEquals(listOf("暂无节目信息"), LiveZoneUpgrade.nowNextLines(null, null))
        assertEquals(listOf("新闻", "下一档 天气"), LiveZoneUpgrade.nowNextLines("新闻", "天气"))
    }
    @Test fun tokens() {
        assertEquals(20, LiveZoneUpgrade.ICON_DP)
        assertTrue(LiveZoneUpgrade.CARD_RADIUS_DP in 12..14)
        assertTrue(LiveZoneUpgrade.CHIP_RADIUS_DP in 12..14)
    }
}

class LiveIconTileMotionTest {
    @org.junit.Test fun paletteAndMotion() {
        org.junit.Assert.assertNotEquals(
            LiveZoneUpgrade.iconPalette("live"), LiveZoneUpgrade.iconPalette("calendar"))
        org.junit.Assert.assertEquals(0, LiveZoneUpgrade.staggerDelayMs(2, true))
        org.junit.Assert.assertFalse(LiveZoneUpgrade.motionEnabled(true))
    }
}
