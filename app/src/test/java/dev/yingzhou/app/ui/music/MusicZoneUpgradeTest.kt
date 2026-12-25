package dev.yingzhou.app.ui.music

import org.junit.Assert.*
import org.junit.Test

/** 音乐区逐页升级纯规则。本机无 JDK，未运行。 */
class MusicZoneUpgradeTest {
    @Test fun heroHeightScalesDownOnNarrow() {
        assertTrue(MusicZoneUpgrade.heroHeightDp(360) < 368)
        assertTrue(MusicZoneUpgrade.heroHeightDp(360) < MusicZoneUpgrade.heroHeightDp(800))
        assertEquals(332, MusicZoneUpgrade.heroHeightDp(1200))
    }
    @Test fun sectionsSkipEmpty() {
        assertEquals(listOf("hero", "charts", "history"),
            MusicZoneUpgrade.discoverSections(false, true, false, true))
    }
    @Test fun metaRankPlaylist() {
        assertEquals("歌手 · 专辑 · 无损",
            MusicZoneUpgrade.songRowMeta("歌手", "专辑", "", "歌手", "无损"))
        assertEquals("01", MusicZoneUpgrade.rankLabel(1))
        assertTrue(MusicZoneUpgrade.rankEmphasized(3))
        assertFalse(MusicZoneUpgrade.rankEmphasized(4))
        assertEquals("音源 · 30 首", MusicZoneUpgrade.playlistMeta("音源", 30))
        assertEquals("音源", MusicZoneUpgrade.playlistMeta("音源", 0))
    }
    @Test fun reloadDiscoverAfterImportingSource() {
        // 导入音源后切回发现/榜单且数据仍空：自动重拉；
        // 已有数据、加载中、歌单/我的页不重复请求。
        val discover = dev.yingzhou.app.music.MusicZoneTab.DISCOVER
        val charts = dev.yingzhou.app.music.MusicZoneTab.CHARTS
        val library = dev.yingzhou.app.music.MusicZoneTab.LIBRARY
        val mine = dev.yingzhou.app.music.MusicZoneTab.MINE
        assertTrue(musicShouldReloadDiscover(discover, true, true, false))
        assertTrue(musicShouldReloadDiscover(charts, true, true, false))
        assertFalse(musicShouldReloadDiscover(discover, false, true, false))
        assertFalse(musicShouldReloadDiscover(discover, true, false, false))
        assertFalse(musicShouldReloadDiscover(discover, true, true, true))
        assertFalse(musicShouldReloadDiscover(library, true, true, false))
        assertFalse(musicShouldReloadDiscover(mine, true, true, false))
    }
    @Test fun controlsDistribution() {
        assertEquals(listOf("previous", "play-pause", "next"), MusicZoneUpgrade.miniBarControls())
        assertEquals(listOf("duration", "more", "favorite"), MusicZoneUpgrade.songRowActions(true))
        assertEquals(20, MusicZoneUpgrade.ICON_DP)
    }
}

class MusicIconTileMotionTest {
    @org.junit.Test fun paletteAndMotion() {
        org.junit.Assert.assertNotEquals(
            MusicZoneUpgrade.iconPalette("heart"), MusicZoneUpgrade.iconPalette("chart"))
        org.junit.Assert.assertEquals(0, MusicZoneUpgrade.staggerDelayMs(2, true))
    }
}
