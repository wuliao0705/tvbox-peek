package dev.yingzhou.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
// 优化35 直播独立区块导航纯规则：底栏四页签模型与返回分层
// （搜索 -> 区块首页 -> 分组 -> 退出区块回主界面），与音乐专区
// MusicZoneNav 同口径。本地无 Java 工具链，未运行，随攒版打包跑全量。
class LiveZoneNavTest {

    @Test fun zoneTabsOrderLabelsIcons() {
        // 底栏顺序即 ordinal：频道（区块首页）/收藏/最近/源管理，
        // 末位「返回主页」是退出动作不在页签模型里（索引=entries.size）。
        assertEquals(
            listOf("频道", "收藏", "最近", "源管理"),
            LiveZoneTab.entries.map { it.label })
        assertEquals(
            listOf("live", "heart", "history", "source"),
            LiveZoneTab.entries.map { it.icon })
        assertEquals(0, LiveZoneTab.ALL.ordinal)
        assertEquals(4, LiveZoneTab.entries.size)
    }

    @Test fun backClearsQueryFirst() {
        // 搜索中无论停在哪个页签/分组，先清搜索词，不退页不退出。
        for (tab in LiveZoneTab.entries) {
            assertEquals(LiveBackAction.CLEAR_QUERY,
                LiveNavRules.backAction(hasQuery = true, tab = tab, hasGroup = false))
            assertEquals(LiveBackAction.CLEAR_QUERY,
                LiveNavRules.backAction(hasQuery = true, tab = tab, hasGroup = true))
        }
    }

    @Test fun backFromSubTabsGoesZoneHome() {
        // 收藏/最近/源管理先回频道页（区块首页），不直接退出区块；
        // 分组态保留（回频道页后再退才清分组）。
        for (tab in listOf(LiveZoneTab.FAVORITES, LiveZoneTab.RECENT,
            LiveZoneTab.SOURCES)) {
            assertEquals(LiveBackAction.GO_CHANNELS,
                LiveNavRules.backAction(hasQuery = false, tab = tab, hasGroup = false))
            assertEquals(LiveBackAction.GO_CHANNELS,
                LiveNavRules.backAction(hasQuery = false, tab = tab, hasGroup = true))
        }
    }

    @Test fun backFromGroupClearsGroupBeforeExit() {
        assertEquals(LiveBackAction.CLEAR_GROUP,
            LiveNavRules.backAction(hasQuery = false,
                tab = LiveZoneTab.ALL, hasGroup = true))
    }

    @Test fun emptySourceManagerTabStillOpensManager() {
        // 无源时点源管理真进管理页（预置源添加在里面），不被空态挡；
        // 频道/收藏/最近无源如实空态。
        assertEquals(LiveEmptySourcePage.SOURCE_MANAGER,
            liveEmptySourcePage(LiveZoneTab.SOURCES))
        for (tab in listOf(LiveZoneTab.ALL, LiveZoneTab.FAVORITES,
            LiveZoneTab.RECENT))
            assertEquals(LiveEmptySourcePage.EMPTY_HINT, liveEmptySourcePage(tab))
    }

    @Test fun categoryRailStaysOnChannelPage() {
        // 频道页无搜索有分组：加载/空/错误态分类轨常驻可换分类；
        // 搜索中、其他页签、无分组不占轨。
        assertTrue(liveCategoryRailVisible(LiveZoneTab.ALL, true, true))
        assertFalse(liveCategoryRailVisible(LiveZoneTab.ALL, false, true))
        assertFalse(liveCategoryRailVisible(LiveZoneTab.ALL, true, false))
        for (tab in listOf(LiveZoneTab.FAVORITES, LiveZoneTab.RECENT,
            LiveZoneTab.SOURCES))
            assertFalse(liveCategoryRailVisible(tab, true, true))
    }

    @Test fun backAtZoneHomeExitsToMain() {
        // 区块首页（频道页、无搜索、无分组）再退才退出回主界面。
        assertEquals(LiveBackAction.EXIT_ZONE,
            LiveNavRules.backAction(hasQuery = false,
                tab = LiveZoneTab.ALL, hasGroup = false))
    }
}
