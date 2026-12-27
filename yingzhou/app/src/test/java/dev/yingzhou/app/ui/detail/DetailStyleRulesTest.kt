package dev.yingzhou.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化03 沉浸版集卡映射：可信才播，不可信不盲播。 */
class DetailStyleRulesTest {

    @Test fun `site episode number parses common namings`() {
        assertEquals(2, DetailStyleRules.siteEpisodeNumber("第2集"))
        assertEquals(12, DetailStyleRules.siteEpisodeNumber("第 12 集"))
        assertEquals(3, DetailStyleRules.siteEpisodeNumber("E03"))
        assertEquals(3, DetailStyleRules.siteEpisodeNumber("S01E03"))
        assertEquals(7, DetailStyleRules.siteEpisodeNumber("7"))
        assertNull(DetailStyleRules.siteEpisodeNumber("正片"))
        assertNull(DetailStyleRules.siteEpisodeNumber(""))
    }

    @Test fun `unique named episode maps to its site index`() {
        val names = listOf("第1集", "第2集", "第3集")
        assertEquals(
            1,
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 3,
                seasonNumber = 1, seasonCount = 1, siteSeason = null,
                siteEpisodeNames = names,
            ),
        )
        // 站源集序与 TMDB 不一致时认集名，不认位置。
        val shuffled = listOf("第3集", "第1集", "第2集")
        assertEquals(
            2,
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 3,
                seasonNumber = 1, seasonCount = 1, siteSeason = null,
                siteEpisodeNames = shuffled,
            ),
        )
    }

    @Test fun `duplicate or season conflicting names do not map`() {
        val duplicate = listOf("第2集", "第2集", "第3集")
        assertNull(
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 3,
                seasonNumber = 1, seasonCount = 1, siteSeason = null,
                siteEpisodeNames = duplicate,
            ),
        )
        // 站源标的是第2季，正在看 TMDB 第1季集卡：不认。
        val names = listOf("第1集", "第2集")
        assertNull(
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 2,
                seasonNumber = 1, seasonCount = 2, siteSeason = 2,
                siteEpisodeNames = names,
            ),
        )
    }

    @Test fun `unnamed episodes map by order only when counts and season align`() {
        val names = listOf("美人首(一)", "美人首(二)", "美人首(三)")
        assertEquals(
            1,
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 3,
                seasonNumber = 1, seasonCount = 1, siteSeason = null,
                siteEpisodeNames = names,
            ),
        )
        // 集数不等（缺集/合集）不按序猜。
        assertNull(
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 4,
                seasonNumber = 1, seasonCount = 1, siteSeason = null,
                siteEpisodeNames = names,
            ),
        )
        // 多季且站源未标季、看的不是第1季：不按序猜。
        assertNull(
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 3,
                seasonNumber = 2, seasonCount = 3, siteSeason = null,
                siteEpisodeNames = names,
            ),
        )
        // 站源标题季号与本季一致时可按序。
        assertEquals(
            1,
            DetailStyleRules.mapTmdbEpisode(
                tmdbEpisodeNumber = 2, tmdbSeasonEpisodeCount = 3,
                seasonNumber = 2, seasonCount = 3, siteSeason = 2,
                siteEpisodeNames = names,
            ),
        )
    }

    @Test fun `range label uses actual episode numbers when descending`() {
        val ranges = DetailStyleRules.episodeRanges(24)
        val ascending = (1..24).toList()
        assertEquals("1-10", DetailStyleRules.rangeLabel(ascending, ranges[0]))
        assertEquals("21-24", DetailStyleRules.rangeLabel(ascending, ranges[2]))
        // 倒序首段卡上是 24..15，标签不得写反成 1-10。
        val descending = (24 downTo 1).toList()
        assertEquals("24-15", DetailStyleRules.rangeLabel(descending, ranges[0]))
        assertEquals("14-5", DetailStyleRules.rangeLabel(descending, ranges[1]))
        assertEquals("4-1", DetailStyleRules.rangeLabel(descending, ranges[2]))
        // 单集区间只写一个集号；空/越界不编标签。
        assertEquals("7", DetailStyleRules.rangeLabel(listOf(7), 0..0))
        assertEquals("", DetailStyleRules.rangeLabel(emptyList(), 0..9))
        assertEquals("", DetailStyleRules.rangeLabel(ascending, 30..39))
    }

    @Test fun `selected range follows first visible card`() {
        val ranges = DetailStyleRules.episodeRanges(24)
        assertEquals(0, DetailStyleRules.selectedRangeIndex(ranges, 0))
        assertEquals(0, DetailStyleRules.selectedRangeIndex(ranges, 9))
        assertEquals(1, DetailStyleRules.selectedRangeIndex(ranges, 10))
        assertEquals(2, DetailStyleRules.selectedRangeIndex(ranges, 23))
        // 可见序号越过尾部取最后一段；无区间不高亮。
        assertEquals(2, DetailStyleRules.selectedRangeIndex(ranges, 99))
        assertEquals(-1, DetailStyleRules.selectedRangeIndex(emptyList(), 0))
    }

    @Test fun `ranges and resume fraction stay honest`() {
        assertEquals(emptyList<IntRange>(), DetailStyleRules.episodeRanges(10))
        assertEquals(
            listOf(0..9, 10..19, 20..23),
            DetailStyleRules.episodeRanges(24),
        )
        assertEquals(0.5f, DetailStyleRules.resumeFraction(1_000, 2_000))
        assertNull(DetailStyleRules.resumeFraction(0, 2_000))
        assertNull(DetailStyleRules.resumeFraction(2_000, 2_000))
        assertNull(DetailStyleRules.resumeFraction(1_000, 0))
    }

    @Test fun `immersive is the only skeleton and night voyage migrates`() {
        // 存量沉浸：保留不写盘。
        val kept = DetailStyleRules.resolveSkeleton("IMMERSIVE")
        assertEquals("IMMERSIVE", kept.styleName)
        assertEquals(false, kept.needsMigration)
        // 存量夜航（旧默认/曾手选）：迁沉浸并写回。
        val migrated = DetailStyleRules.resolveSkeleton("NIGHT_VOYAGE")
        assertEquals("IMMERSIVE", migrated.styleName)
        assertEquals(true, migrated.needsMigration)
        // 缺失/未知（新装或旧 JSON 无字段）：落沉浸并写回，不回旧默认。
        assertEquals(true, DetailStyleRules.resolveSkeleton(null).needsMigration)
        assertEquals("IMMERSIVE", DetailStyleRules.resolveSkeleton("unknown").styleName)
        assertEquals(true, DetailStyleRules.resolveSkeleton("unknown").needsMigration)
    }

    @Test fun `episode card scroll target keeps highlight in view`() {
        assertEquals(0, DetailStyleRules.episodeCardScrollTarget(null, 40))
        assertEquals(0, DetailStyleRules.episodeCardScrollTarget(0, 40))
        assertEquals(10, DetailStyleRules.episodeCardScrollTarget(11, 40))
        assertEquals(0, DetailStyleRules.episodeCardScrollTarget(99, 40))
        assertEquals(0, DetailStyleRules.episodeCardScrollTarget(3, 0))
    }

    @Test fun `compact spec caps rating person and episode code sizes`() {
        // 大字只留一处层级：评分 26、人物名 24、集占位集号 20。
        assertEquals(26, DetailStyleRules.RATING_SCORE_SP)
        assertEquals(24, DetailStyleRules.PERSON_NAME_SP)
        assertEquals(20, DetailStyleRules.EPISODE_DIALOG_CODE_SP)
        assertTrue(DetailStyleRules.RATING_SCORE_SP > DetailStyleRules.PERSON_NAME_SP)
    }
}
