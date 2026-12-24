package dev.yingzhou.app.data.identity

import org.junit.Assert.*
import org.junit.Test

/** 路E：统一内容身份与同集映射。 */
class ContentIdentityTest {

    private fun cand(
        title: String, year: Int? = null, kind: WorkKind = WorkKind.VIDEO,
        aliases: List<String> = emptyList(), ext: Set<String> = emptySet(),
        ref: SourceRef? = null,
    ) = WorkCandidate(title, year, kind, aliases, ext, ref)

    @Test fun normalizeStripsNoiseAndPunct() {
        assertEquals("庆余年", TitleNormalizer.normalize("庆余年【高清】"))
        assertEquals("thematrix", TitleNormalizer.normalize("The Matrix (蓝光)"))
        assertEquals("庆余年", TitleNormalizer.normalize("庆余年 第二季", stripSeason = true))
    }

    @Test fun extractYearOrNull() {
        assertEquals(2024, TitleNormalizer.extractYear("庆余年 (2024)"))
        assertNull(TitleNormalizer.extractYear("庆余年"))
    }

    @Test fun sameTitleSameYearMerges() {
        assertTrue(ContentIdentityResolver.isSameWork(cand("庆余年", 2019), cand("庆余年 高清", 2019)))
    }

    @Test fun sameTitleDifferentYearNotMerged() {
        // 同名差多年：翻拍/续作，不误合并。
        assertFalse(ContentIdentityResolver.isSameWork(cand("射雕英雄传", 1983), cand("射雕英雄传", 2017)))
    }

    @Test fun externalIdWinsOverEverything() {
        val a = cand("甲", 2000, WorkKind.VIDEO, ext = setOf("tmdb:1"))
        val b = cand("乙", 2020, WorkKind.NOVEL, ext = setOf("tmdb:1"))
        assertEquals(100, ContentIdentityResolver.sameWorkScore(a, b))
    }

    @Test fun crossKindSameNameNotMerged() {
        assertFalse(
            ContentIdentityResolver.isSameWork(
                cand("庆余年", 2019, WorkKind.VIDEO),
                cand("庆余年", 2019, WorkKind.NOVEL),
            ),
        )
    }

    @Test fun aliasHitMerges() {
        val a = cand("The Matrix", 1999, aliases = listOf("黑客帝国"))
        val b = cand("黑客帝国", 1999)
        assertTrue(ContentIdentityResolver.isSameWork(a, b))
    }

    @Test fun unknownYearSameTitleSameKindMerges() {
        // 60+10=70 恰达阈值。
        assertTrue(ContentIdentityResolver.isSameWork(cand("长安的荔枝"), cand("长安的荔枝")))
    }

    @Test fun mergeGroupsRefsAndDedups() {
        val merged = ContentIdentityResolver.merge(
            listOf(
                cand("庆余年", 2019, ref = SourceRef("s1", "1")),
                cand("庆余年", 2019, ref = SourceRef("s2", "9")),
                cand("庆余年", 2019, ref = SourceRef("s1", "1")),
                cand("繁花", 2023, ref = SourceRef("s1", "2")),
            ),
        )
        assertEquals(2, merged.size)
        assertEquals(2, merged.first { it.title == "庆余年" }.refs.size)
    }

    @Test fun entityIdPrefersExternal() {
        assertEquals("ext:tmdb:5", ContentIdentityResolver.entityIdOf(cand("x", ext = setOf("tmdb:5"))))
        assertTrue(ContentIdentityResolver.entityIdOf(cand("庆余年", 2019)).startsWith("work:庆余年|2019|"))
    }

    @Test fun parseEpisodeVariants() {
        assertEquals(EpisodeKey(1, 12), EpisodeMapping.parse("第12集"))
        assertEquals(EpisodeKey(2, 3), EpisodeMapping.parse("第二季 第3集"))
        assertEquals(EpisodeKey(1, 8), EpisodeMapping.parse("EP08"))
        assertEquals(EpisodeKey(2, 5), EpisodeMapping.parse("S02E05"))
        assertEquals(EpisodeKey(1, 21), EpisodeMapping.parse("第二十一集"))
    }

    @Test fun parseSpecialAndNoNumber() {
        assertTrue(EpisodeMapping.parse("特别篇").special)
        assertNull(EpisodeMapping.parse("预告片").number)
        assertNull(EpisodeMapping.parse("2024").number)
    }

    @Test fun chineseNumber() {
        assertEquals(10, EpisodeMapping.chineseNumber("十"))
        assertEquals(21, EpisodeMapping.chineseNumber("二十一"))
        assertEquals(108, EpisodeMapping.chineseNumber("一百零八"))
        assertNull(EpisodeMapping.chineseNumber("abc"))
    }

    @Test fun findSameAndNextEpisode() {
        val target = (1..5).map { EpisodeMapping.refOf("s2", "e$it", "第${it}集") }
        assertEquals("e3", EpisodeMapping.findSameEpisode(EpisodeKey(1, 3), target)?.episodeId)
        assertNull(EpisodeMapping.findSameEpisode(EpisodeKey(1, 9), target))
        assertEquals("e4", EpisodeMapping.findNextEpisode(EpisodeKey(1, 3), target)?.episodeId)
        assertNull(EpisodeMapping.findNextEpisode(EpisodeKey(1, 5), target))
    }

    @Test fun sortedPutsSpecialLast() {
        val eps = listOf(
            EpisodeMapping.refOf("s", "sp", "特别篇"),
            EpisodeMapping.refOf("s", "e2", "第2集"),
            EpisodeMapping.refOf("s", "e1", "第1集"),
        )
        assertEquals(listOf("e1", "e2", "sp"), EpisodeMapping.sorted(eps).map { it.episodeId })
    }
}
