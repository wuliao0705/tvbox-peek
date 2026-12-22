package dev.yingzhou.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
// 直播重设计纯规则：横幅三档、ticker 隔离判定、节目单时间轴标记、收藏货架截断。
// 本地无 Java 工具链，未运行，随攒版打包跑全量。
class LiveRedesignRulesTest {

    @Test fun bannerModePriority() {
        assertEquals(LiveRules.LiveBannerMode.LAST,
            LiveRules.liveBannerMode(hasLast = true, hasHot = true))
        assertEquals(LiveRules.LiveBannerMode.LAST,
            LiveRules.liveBannerMode(hasLast = true, hasHot = false))
        assertEquals(LiveRules.LiveBannerMode.HOT,
            LiveRules.liveBannerMode(hasLast = false, hasHot = true))
        assertEquals(LiveRules.LiveBannerMode.SOURCE,
            LiveRules.liveBannerMode(hasLast = false, hasHot = false))
    }

    @Test fun rowsNeedNowOnlyWhenEpgFilterOrSortActive() {
        // 默认排序、无筛选：ticker 不触发整表重算。
        assertFalse(LiveRules.rowsNeedNow(
            LiveSort.SOURCE, onlyProgramme = false,
            hasEpg = true, channelTab = true))
        assertFalse(LiveRules.rowsNeedNow(
            LiveSort.NAME, onlyProgramme = false,
            hasEpg = true, channelTab = true))
        assertFalse(LiveRules.rowsNeedNow(
            LiveSort.FAVORITES, onlyProgramme = false,
            hasEpg = true, channelTab = true))
        // 只看有节目单 / 节目单优先在频道页真生效时才依赖时刻。
        assertTrue(LiveRules.rowsNeedNow(
            LiveSort.SOURCE, onlyProgramme = true,
            hasEpg = true, channelTab = true))
        assertTrue(LiveRules.rowsNeedNow(
            LiveSort.EPG, onlyProgramme = false,
            hasEpg = true, channelTab = true))
        // 无节目单或不在频道页：筛选/排序不生效，不依赖时刻。
        assertFalse(LiveRules.rowsNeedNow(
            LiveSort.EPG, onlyProgramme = true,
            hasEpg = false, channelTab = true))
        assertFalse(LiveRules.rowsNeedNow(
            LiveSort.EPG, onlyProgramme = true,
            hasEpg = true, channelTab = false))
    }

    @Test fun timelineMarkerBeforeFirstUnfinished() {
        val programmes = listOf(
            0L to 100L, 100L to 200L, 200L to 300L)
        // 正在播第二条：标记插在它之前。
        assertEquals(1, LiveRules.timelineMarkerIndex(programmes, 150L))
        // 恰在分界：第一条已结束，标记在第二条前。
        assertEquals(1, LiveRules.timelineMarkerIndex(programmes, 100L))
        // 全部未播：标记在最前。
        assertEquals(0, LiveRules.timelineMarkerIndex(programmes, -1L))
        // 全部播完：标记在末尾。
        assertEquals(3, LiveRules.timelineMarkerIndex(programmes, 300L))
        // 空表。
        assertEquals(0, LiveRules.timelineMarkerIndex(emptyList(), 100L))
        // 节目间空档：标记在下一条未播之前。
        assertEquals(1, LiveRules.timelineMarkerIndex(
            listOf(0L to 100L, 200L to 300L), 150L))
    }

    @Test fun shelfTruncates() {
        assertEquals(listOf(1, 2, 3), LiveRules.shelf(listOf(1, 2, 3)))
        assertEquals((1..12).toList(), LiveRules.shelf((1..30).toList()))
        assertEquals(listOf(1, 2), LiveRules.shelf(listOf(1, 2, 3), limit = 2))
        assertEquals(emptyList<Int>(), LiveRules.shelf(listOf(1), limit = 0))
        assertEquals(emptyList<Int>(), LiveRules.shelf(emptyList<Int>()))
    }
}
