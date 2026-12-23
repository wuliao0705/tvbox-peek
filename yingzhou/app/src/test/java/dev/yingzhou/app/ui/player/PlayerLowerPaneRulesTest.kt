package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLowerPaneRulesTest {

    @Test fun previewWindowKeepsCurrentVisible() {
        // 总数不超过窗大小整段显示；空总数为空区间。
        assertEquals(0..9, PlayerLowerPaneRules.previewRange(10, 3, 24))
        assertTrue(PlayerLowerPaneRules.previewRange(0, 0, 24).isEmpty())
        assertTrue(PlayerLowerPaneRules.previewRange(10, 3, 0).isEmpty())
        // 当前集居中，首尾钳制不越界。
        assertEquals(0..23, PlayerLowerPaneRules.previewRange(100, 0, 24))
        assertEquals(28..51, PlayerLowerPaneRules.previewRange(100, 40, 24))
        assertEquals(76..99, PlayerLowerPaneRules.previewRange(100, 99, 24))
        // 切集瞬间旧索引越界先钳制，窗仍含钳制后的当前集。
        assertEquals(76..99, PlayerLowerPaneRules.previewRange(100, 500, 24))
        assertEquals(0..23, PlayerLowerPaneRules.previewRange(100, -5, 24))
        // 长标题行窗更小。
        assertEquals(8..12, PlayerLowerPaneRules.previewRange(30, 10, 5))
        assertEquals(24, PlayerLowerPaneRules.previewSize(useRows = false))
        assertEquals(5, PlayerLowerPaneRules.previewSize(useRows = true))
        assertTrue(PlayerLowerPaneRules.previewTruncated(100, 24))
        assertFalse(PlayerLowerPaneRules.previewTruncated(24, 24))
    }

    @Test fun metaLineDropsBlanksPlaceholdersAndDuplicates() {
        assertEquals(
            "2024 · 大陆 · 剧情",
            PlayerLowerPaneRules.metaLine(
                listOf(" 2024 ", "", "大陆", "未知", "剧情", "2024", "null", "暂无"),
            ),
        )
        assertEquals("", PlayerLowerPaneRules.metaLine(listOf("", "未知", " null ")))
        assertEquals("更新至32集", PlayerLowerPaneRules.metaLine(listOf("更新至32集")))
    }

    @Test fun ratingGateHidesExternalScoresForSkippedCategories() {
        assertTrue(PlayerLowerPaneRules.ratingVisible("豆瓣", showExternal = true))
        assertTrue(PlayerLowerPaneRules.ratingVisible("TMDB", showExternal = true))
        assertTrue(PlayerLowerPaneRules.ratingVisible("站点", showExternal = false))
        assertFalse(PlayerLowerPaneRules.ratingVisible("豆瓣", showExternal = false))
        assertFalse(PlayerLowerPaneRules.ratingVisible("TMDB", showExternal = false))
    }

    @Test fun nowPlayingLabelNeverRepeatsOrInvents() {
        assertEquals(
            "正在播放 · 第3集 · 线路一 · 某源",
            PlayerLowerPaneRules.nowPlayingLabel("第3集", "线路一", "某源"),
        )
        assertEquals(
            "正在播放 · 第3集",
            PlayerLowerPaneRules.nowPlayingLabel("第3集", "", ""),
        )
        assertEquals("正在播放", PlayerLowerPaneRules.nowPlayingLabel("", "", ""))
        // 线路名与集名相同时不重复一段。
        assertEquals(
            "正在播放 · 正片",
            PlayerLowerPaneRules.nowPlayingLabel("正片", "正片", ""),
        )
    }

    @Test fun episodeSubtitleShowsWindowOnlyWhenTruncated() {
        assertEquals("暂无剧集", PlayerLowerPaneRules.episodeSectionSubtitle(0, IntRange.EMPTY))
        assertEquals("共 12 集", PlayerLowerPaneRules.episodeSectionSubtitle(12, 0..11))
        assertEquals(
            "共 100 集 · 显示第 29–52 集",
            PlayerLowerPaneRules.episodeSectionSubtitle(100, 28..51),
        )
    }

    @Test fun recommendationMetaAndDedupe() {
        assertEquals(
            "更新至32集 · 国产剧",
            PlayerLowerPaneRules.recommendationMeta("更新至32集", "国产剧"),
        )
        assertEquals("", PlayerLowerPaneRules.recommendationMeta("", "未知"))
        // 重复 vodId 只留首个；空 id 无法判重按位置保留。
        assertEquals(
            listOf(0, 1, 3, 4),
            PlayerLowerPaneRules.dedupeIndices(listOf("a", "b", "a", "", "")),
        )
        assertEquals(emptyList<Int>(), PlayerLowerPaneRules.dedupeIndices(emptyList()))
    }
}
