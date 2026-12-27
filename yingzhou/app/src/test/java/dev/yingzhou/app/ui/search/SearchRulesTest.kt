package dev.yingzhou.app.ui.search

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.player.SourceSearchGroup
import dev.yingzhou.app.ui.player.SourceSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRulesTest {

    private fun source(
        id: String,
        name: String = id,
        groupName: String = "接口",
        searchable: Boolean = true,
        quick: Boolean = true,
    ) = SearchSource(
        RecommendationSnapshot(id, "", "", "CMS", null),
        name, "g-$groupName", groupName, searchable, quick,
    )

    private fun result(source: SearchSource, vodId: String, name: String) =
        SourceSearchResult(Vod(vodId = vodId, vodName = name),
            RecommendationSnapshot(source.id, "", "", "CMS", null))

    @Test fun doubanScoreWinsAndFormatsToOneDecimal() {
        val vod = Vod(vodScore = "7.25", vodDoubanScore = "8.64")
        assertEquals("豆瓣 8.6", searchScoreLabel(vod))
    }

    @Test fun siteScoreUsedWhenDoubanMissing() {
        assertEquals("评分 7.3", searchScoreLabel(Vod(vodScore = "7.25", vodDoubanScore = "0")))
    }

    @Test fun invalidScoresAreHiddenNotFabricated() {
        listOf("", " ", "0", "0.0", "-1", "11", "暂无", "8.5分").forEach { raw ->
            assertNull(raw, searchScoreLabel(Vod(vodScore = raw, vodDoubanScore = raw)))
        }
        assertEquals("评分 10.0", searchScoreLabel(Vod(vodScore = "10")))
    }

    @Test fun metaLineSkipsBlanksAndDuplicates() {
        val vod = Vod(vodYear = "2024", vodArea = "中国大陆", typeName = "剧情",
            vodRemarks = "更新至12集")
        assertEquals("2024 · 中国大陆 · 剧情 · 更新至12集", searchMetaLine(vod))
        assertEquals("", searchMetaLine(Vod()))
        assertEquals("2024", searchMetaLine(Vod(vodYear = "2024", vodArea = "2024")))
    }

    @Test fun sourceLabelDedupesGroupAndName() {
        assertEquals("接口 · 站源", searchSourceLabel(source("a", "站源", "接口")))
        assertEquals("同名", searchSourceLabel(source("a", "同名", "同名")))
        assertEquals("", searchSourceLabel(source("a", "", "")))
    }

    @Test fun suggestionsComeOnlyFromHistory() {
        val history = listOf("流浪地球", "流浪地球2", "地球往事", "三体")
        assertEquals(listOf("流浪地球2", "地球往事"),
            searchHistorySuggestions(history, "地球").filter { it != "流浪地球" })
        // 与当前输入完全相同的不再建议；空输入不建议（不编造热门）。
        assertEquals(listOf("流浪地球2"), searchHistorySuggestions(history, "流浪地球"))
        assertTrue(searchHistorySuggestions(history, "  ").isEmpty())
        assertTrue(searchHistorySuggestions(emptyList(), "三").isEmpty())
        assertEquals(2, searchHistorySuggestions(history, "球", limit = 2).size)
    }

    @Test fun sourceCountsOnlyCountSearchable() {
        val sources = listOf(
            source("a", quick = true),
            source("b", quick = false),
            source("c", searchable = false, quick = true),
        )
        assertEquals(2 to 1, searchSourceCounts(sources))
        assertEquals(0 to 0, searchSourceCounts(emptyList()))
    }

    @Test fun pruneDropsStaleSelectedIdsOnly() {
        val sources = listOf(source("a"), source("b"))
        assertEquals(setOf("a"), pruneSelectedSources(setOf("a", "gone"), sources))
        val kept = setOf("a", "b")
        assertSame(kept, pruneSelectedSources(kept, sources))
        assertTrue(pruneSelectedSources(emptySet(), sources).isEmpty())
    }

    @Test fun filterHidesEmptyGroupsAndMatchesTitles() {
        val a = source("a", "甲站")
        val b = source("b", "乙站")
        val groups = listOf(
            SourceSearchGroup(a, listOf(result(a, "1", "三体"), result(a, "2", "流浪地球"))),
            SourceSearchGroup(b, emptyList()),
        )
        // 无筛选：空组保留（说明该来源没结果）。
        assertEquals(2, visibleSearchGroups(groups, "").size)
        // 片名筛选：只留命中条目，空组不刷屏。
        val byTitle = visibleSearchGroups(groups, "三体")
        assertEquals(1, byTitle.size)
        assertEquals(listOf("三体"), byTitle[0].second.map { it.vod.vodName })
        // 来源名筛选：整组保留；无结果的来源在筛选时隐藏。
        assertEquals(1, visibleSearchGroups(groups, "甲站").size)
        assertTrue(visibleSearchGroups(groups, "乙站").isEmpty())
        assertTrue(visibleSearchGroups(groups, "不存在").isEmpty())
    }

    @Test fun railKeepsOrderWhileSearchingAndSinksEmptyWhenDone() {
        val a = source("a"); val b = source("b"); val c = source("c")
        val groups = listOf(
            SourceSearchGroup(a, emptyList()),
            SourceSearchGroup(b, listOf(result(b, "1", "片"))),
            SourceSearchGroup(c, emptyList(), error = "失败"),
        )
        assertEquals(listOf("a", "b", "c"),
            searchRailGroups(groups, searching = true).map { it.source.id })
        assertEquals(listOf("b", "a", "c"),
            searchRailGroups(groups, searching = false).map { it.source.id })
    }

    @Test fun defaultSourcePrefersManualThenFirstWithResults() {
        val a = source("a"); val b = source("b")
        val groups = listOf(
            SourceSearchGroup(a, emptyList()),
            SourceSearchGroup(b, listOf(result(b, "1", "片"))),
        )
        assertEquals("b", defaultSearchSourceId(groups, null))
        assertEquals("a", defaultSearchSourceId(groups, "a"))
        assertEquals("b", defaultSearchSourceId(groups, "gone"))
        assertNull(defaultSearchSourceId(emptyList(), null))
    }

    @Test fun titleRankExactPrefixContainsOther() {
        assertEquals(0, searchTitleRank("庆余年", "庆余年"))
        // 季/年后缀与标点归一后仍算精确/前缀，不被写法差异埋没。
        assertEquals(0, searchTitleRank("庆余年", "庆余年 第二季（2024）"))
        assertEquals(1, searchTitleRank("庆余年", "庆余年：外传"))
        assertEquals(2, searchTitleRank("庆余年", "新版庆余年传"))
        assertEquals(3, searchTitleRank("庆余年", "无关推荐"))
        assertEquals(3, searchTitleRank("庆余年", ""))
        // 只搜年份时归一为空，退回原文比较仍能分级。
        assertEquals(0, searchTitleRank("2024", "2024"))
        assertEquals(1, searchTitleRank("2024", "2024贺岁档"))
    }

    @Test fun sortByTitleKeepsSameRankOriginalOrderAndKeepsOthers() {
        val a = source("a")
        val items = listOf(
            result(a, "1", "无关推荐甲"),
            result(a, "2", "庆余年外传"),
            result(a, "3", "新版庆余年传"),
            result(a, "4", "庆余年"),
            result(a, "5", "庆余年第二季"),
            result(a, "6", "无关推荐乙"),
            result(a, "7", "庆余年番外"),
        )
        val sorted = sortSearchResultsByTitle("庆余年", items)
        // 精确(4,5 保原序) > 前缀(2,7) > 包含(3) > 其他(1,6)；其他只沉底不剔除。
        assertEquals(listOf("4", "5", "2", "7", "3", "1", "6"),
            sorted.map { it.vod.vodId })
        assertEquals(items.size, sorted.size)
        // 空关键词不重排。
        assertSame(items, sortSearchResultsByTitle("  ", items))
    }

    @Test fun aggregateMergesSameTitleAcrossSources() {
        val a = source("a", "甲站"); val b = source("b", "乙站"); val c = source("c", "丙站")
        fun r(src: SearchSource, id: String, name: String, year: String = "2024",
              remarks: String = "", pic: String = "") =
            SourceSearchResult(Vod(vodId = id, vodName = name, vodYear = year,
                vodRemarks = remarks, vodPic = pic),
                RecommendationSnapshot(src.id, "", "", "CMS", null))
        val groups = listOf(
            SourceSearchGroup(a, listOf(r(a, "1", "庆余年", remarks = "更新至12集"))),
            SourceSearchGroup(b, listOf(r(b, "2", "庆余年（2024）", remarks = "更新至36集 4K", pic = "p"))),
            SourceSearchGroup(c, listOf(r(c, "3", "庆余年", year = "2019"),
                r(c, "4", "庆余年第二季"))),
        )
        val hits = aggregateSearchResults("庆余年", groups)
        // 2024 版两源合并；2019 版与第二季不误合并。
        assertEquals(3, hits.size)
        val merged = hits.first { it.sourceCount == 2 }
        assertEquals(36, merged.maxEpisodes)
        assertEquals("4K", merged.qualityLabel)
        assertEquals("b", merged.primarySource.id)
        // 来源筛选只看甲站：只剩甲站那条聚合。
        val onlyA = aggregateSearchResults("庆余年", groups, sourceFilterId = "a")
        assertEquals(1, onlyA.size)
        assertEquals(1, onlyA[0].sourceCount)
    }

    @Test fun aggregateSortEpisodesAndExactFirst() {
        val a = source("a")
        fun r(id: String, name: String, remarks: String) = SourceSearchResult(
            Vod(vodId = id, vodName = name, vodRemarks = remarks),
            RecommendationSnapshot(a.id, "", "", "CMS", null))
        val groups = listOf(SourceSearchGroup(a, listOf(
            r("1", "庆余年外传", "全80集"),
            r("2", "庆余年", "更新至5集"),
            r("3", "新版庆余年传", "全40集"),
        )))
        val byEpisodes = aggregateSearchResults("庆余年", groups,
            sort = SearchAggregateSort.EPISODES)
        // 精确命中恒置顶，其余按集数降序。
        assertEquals(listOf("2", "1", "3"), byEpisodes.map { it.primary.vod.vodId })
        assertEquals(12, searchEpisodeCount(Vod(vodRemarks = "更新至第12集")))
        assertEquals(0, searchEpisodeCount(Vod(vodRemarks = "已完结")))
        assertEquals("1080P", searchQualityLabel(Vod(vodRemarks = "1080P高清")))
        assertNull(searchQualityLabel(Vod(vodRemarks = "更新至12集")))
    }

    @Test fun sourceStatusSummaryCountsRealStates() {
        val a = source("a"); val b = source("b"); val c = source("c"); val d = source("d")
        val groups = listOf(
            SourceSearchGroup(a, listOf(result(a, "1", "片"))),
            SourceSearchGroup(b, emptyList()),
            SourceSearchGroup(c, emptyList(), error = "搜索超时，可重试"),
            SourceSearchGroup(d, emptyList(), loading = true),
        )
        assertEquals(SearchSourceStatusSummary(1, 1, 1, 1),
            searchSourceStatusSummary(groups))
    }
}

class BestMatchSplitTest {
    private fun hit(key: String) = AggregatedSearchHit(
        key = key,
        primary = SourceSearchResult(Vod(vodId = key, vodName = key),
            RecommendationSnapshot("s", "", "", "CMS", null)),
        primarySource = SearchSource(
            RecommendationSnapshot("s", "", "", "CMS", null), "源", "g", "接口", true, true),
        variants = emptyList(), sourceCount = 1, maxEpisodes = 0,
        qualityLabel = null, titleRank = 0)

    @Test fun `相关度首条升最佳匹配`() {
        val (best, rest) = bestMatchSplit(listOf(hit("a"), hit("b")),
            SearchAggregateSort.RELEVANCE, filtering = false)
        assertEquals("a", best?.key); assertEquals(listOf("b"), rest.map { it.key })
    }
    @Test fun `换排序或筛选或单条不拆`() {
        assertNull(bestMatchSplit(listOf(hit("a"), hit("b")),
            SearchAggregateSort.EPISODES, false).first)
        assertNull(bestMatchSplit(listOf(hit("a"), hit("b")),
            SearchAggregateSort.RELEVANCE, true).first)
        assertNull(bestMatchSplit(listOf(hit("a")),
            SearchAggregateSort.RELEVANCE, false).first)
    }

    @Test fun `无关首条不标最佳匹配`() {
        val unrelated = hit("x").copy(titleRank = 3)
        assertNull(bestMatchSplit(listOf(unrelated, hit("b")),
            SearchAggregateSort.RELEVANCE, false).first)
    }
    @Test fun exactModeKeepsOnlyExactAndPrefixHits() {
        val a = source("a")
        val groups = listOf(SourceSearchGroup(a, listOf(
            result(a, "1", "云初令"), result(a, "2", "云初令外传"),
            result(a, "3", "等风等云初"), result(a, "4", "蝶双飞"))))
        val hits = aggregateSearchResults("云初令", groups)
        assertEquals(hits.size, filterSearchMatchMode(hits, SearchMatchMode.FUZZY).size)
        val exact = filterSearchMatchMode(hits, SearchMatchMode.EXACT)
            .map { it.primary.vod.vodName }.toSet()
        assertEquals(setOf("云初令", "云初令外传"), exact)
        assertEquals(SearchMatchMode.EXACT, SearchMatchMode.FUZZY.toggled())
    }

    @Test fun sourceRailShowsOnlyWithRoomAndManyGroups() {
        assertTrue(SearchSourceRailSpec.showRail(360, 12))
        assertTrue(!SearchSourceRailSpec.showRail(320, 12))
        // 单源也显示左栏；独立搜索页恒显示（搜中零组/窄窗也不消失）。
        assertTrue(SearchSourceRailSpec.showRail(800, 1))
        assertTrue(SearchSourceRailSpec.showRail(360, 0, always = true))
        assertTrue(SearchSourceRailSpec.showRail(320, 1, always = true))
        assertTrue(SearchSourceRailSpec.RAIL_WIDTH_DP in 128..144)
    }

    @Test fun searchLayoutDefaultsThreeCardsRow() {
        // 缺失/未知偏好回三列默认，已存选择照常尊重。
        assertEquals(SearchResultLayout.THREE, SearchResultLayout.fromPreference(null))
        assertEquals(SearchResultLayout.THREE, SearchResultLayout.fromPreference("bogus"))
        assertEquals(SearchResultLayout.CARDS, SearchResultLayout.fromPreference("cards_2"))
        assertEquals(SearchResultLayout.LIST, SearchResultLayout.fromPreference("list"))
        // 默认三卡一行；可切双列/列表；宽窗网格增一列、列表恒一列。
        assertEquals(3, searchEffectiveColumns(SearchResultLayout.THREE, 360))
        assertEquals(2, searchEffectiveColumns(SearchResultLayout.CARDS, 360))
        assertEquals(1, searchEffectiveColumns(SearchResultLayout.LIST, 360))
        assertEquals(4, searchEffectiveColumns(SearchResultLayout.THREE, 800))
        assertEquals(1, searchEffectiveColumns(SearchResultLayout.LIST, 800))
        // 右栏实宽过窄减列保卡宽（小屏+左站源栏），未知宽不减。
        assertEquals(2, searchEffectiveColumns(SearchResultLayout.THREE, 184))
        assertEquals(3, searchEffectiveColumns(SearchResultLayout.THREE, 224))
        assertEquals(1, searchEffectiveColumns(SearchResultLayout.CARDS, 160))
        assertEquals(3, searchEffectiveColumns(SearchResultLayout.THREE, 0))
    }
}
