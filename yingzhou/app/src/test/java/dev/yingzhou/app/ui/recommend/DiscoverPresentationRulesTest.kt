package dev.yingzhou.app.ui.recommend

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.DiscoverKind
import dev.yingzhou.app.recommendation.DiscoverTitle
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SearchSource
import org.junit.Assert.*
import org.junit.Test

class DiscoverPresentationRulesTest {
    private fun title(name: String = "示例影片", year: String = "2026", kind: DiscoverKind = DiscoverKind.MOVIE) =
        DiscoverTitle("douban:1", "douban", "1", name, year = year, kind = kind)
    private fun source(id: String, name: String = "影视·正经·$id", kind: String = "CMS", enabled: Boolean = true) =
        SearchSource(RecommendationSnapshot(id, "", "", kind, null), name, "group", "接口", searchable = enabled)

    @Test fun allEligibleSourcesAreRetainedPastTwentiethEntry() {
        val input = (1..45).map { source("source$it") }
        val selected = discoverPlaybackSources(input)
        assertEquals(45, selected.size)
        assertSame(input[20], selected[20])
        assertSame(input.last().snapshot, selected.last().snapshot)
    }
    @Test fun nonVideoDisabledAndDuplicateSourcesAreFiltered() {
        val movie = source("movie")
        val input = listOf(movie, movie, source("novel", "阅读·正经·书站", "PYTHON"),
            source("pics", "图集·正经·图片", "PYTHON"), source("disabled", enabled = false),
            source("legacy", kind = "LEGADO"), source("live", kind = "LIVE"), source("mixed", "聚合·正经·混合", "PYTHON"))
        assertEquals(listOf("movie", "mixed"), discoverPlaybackSources(input).map { it.id })
    }
    @Test fun longQueryIsNormalizedToSameStoredAndRequestedValue() {
        assertEquals(120, discoverQuery("  " + "字".repeat(121) + "  ").length)
        assertEquals("", discoverQuery(" \n\t "))
        assertEquals("示例", discoverQuery(" 示例 "))
    }
    @Test fun exactTitleAndYearBeatPartialTitle() {
        val exact = Vod(vodName = "示例影片", vodYear = "2026", typeName = "电影")
        val partial = exact.copy(vodName = "示例影片幕后")
        assertEquals(108, discoverTitleScore(title(), exact))
        assertTrue(discoverTitleMatches(title(), exact))
        assertTrue(discoverTitleScore(title(), partial) < discoverTitleScore(title(), exact))
        assertFalse(discoverTitleMatches(title(), partial))
    }
    @Test fun mismatchedYearsAndMediaKindsAreNotStrongMatches() {
        assertEquals(0, discoverTitleScore(title(), Vod(vodName = "示例影片", vodYear = "2025", typeName = "电影")))
        assertEquals(0, discoverTitleScore(title(), Vod(vodName = "示例影片", typeName = "电视剧")))
        assertEquals(0, discoverTitleScore(title(kind = DiscoverKind.TV), Vod(vodName = "示例影片", typeName = "电影")))
        assertEquals(0, discoverTitleScore(title(), Vod(vodName = "示例影片", contentType = "novel")))
    }
    @Test fun originalTitleAndUnicodePunctuationAreMatched() {
        val known = title("示例影片").copy(originalTitle = "Some Film")
        assertTrue(discoverTitleMatches(known, Vod(vodName = "Some—Film", vodYear = "2026")))
        assertFalse(discoverTitleMatches(title("三体"), Vod(vodName = "三")))
        assertEquals(0, discoverTitleScore(title(), Vod(vodName = "其他片")))
    }
}
