package dev.yingzhou.app.recommendation

import com.google.gson.JsonParser
import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TMDB 详情子页数据面单测：季/集/主创/人物解析、合并透传、功能键状态。 */
class TmdbDetailRulesTest {

    private fun obj(json: String) = JsonParser.parseString(json).asJsonObject
    private val image: (String, String) -> String = { path, size ->
        if (path.isBlank()) "" else "https://image.tmdb.org/t/p/$size$path"
    }

    @Test
    fun `季列表跳过无集数季并按季号排序`() {
        val seasons = TitleDetailRepository.parseTmdbSeasons(obj("""
            {"seasons":[
              {"season_number":2,"name":"第 2 季","episode_count":10,"poster_path":"/s2.jpg","air_date":"2025-01-01"},
              {"season_number":0,"name":"特别篇","episode_count":0},
              {"season_number":1,"name":"Season 1","episode_count":47,"poster_path":"/s1.jpg"}
            ]}"""), image)
        assertEquals(listOf(1, 2), seasons.map { it.seasonNumber })
        assertEquals("第 1 季", TitleDetailRules.seasonLabel(seasons[0]))
        assertEquals("第 2 季", TitleDetailRules.seasonLabel(seasons[1]))
        assertTrue(seasons[0].poster.endsWith("/w500/s1.jpg"))
    }

    @Test
    fun `集列表解析剧照编号与评分`() {
        val episodes = TitleDetailRepository.parseTmdbEpisodes(obj("""
            {"episodes":[
              {"episode_number":3,"name":"嘉兰入林府","still_path":"/e3.jpg","overview":"简介","air_date":"2026-09-11","runtime":45,"vote_average":8.2},
              {"episode_number":1,"name":"初见","still_path":"","overview":"","runtime":0}
            ]}"""), image)
        assertEquals(listOf(1, 3), episodes.map { it.episodeNumber })
        assertEquals("E03", TitleDetailRules.episodeLabel(3))
        assertEquals("E100", TitleDetailRules.episodeLabel(100))
        assertEquals(8.2, episodes[1].voteAverage, 0.001)
        assertEquals("", episodes[0].still)
    }

    @Test
    fun `主创只取关键岗位且同人合并`() {
        val crew = TitleDetailRepository.parseTmdbCrew(obj("""
            {"crew":[
              {"id":1,"name":"黄颖湘","job":"Director","profile_path":"/a.jpg"},
              {"id":1,"name":"黄颖湘","job":"Writer","profile_path":"/a.jpg"},
              {"id":2,"name":"路人","job":"Gaffer","profile_path":""},
              {"id":3,"name":"陈丹","jobs":[{"job":"Director"}]}
            ]}"""), image)
        assertEquals(2, crew.size)
        assertEquals("Director / Writer", crew[0].role)
        assertEquals(1, crew[0].personId)
    }

    @Test
    fun `人物解析字段别名相册与性别`() {
        val person = TitleDetailRepository.parseTmdbPerson(obj("""
            {"id":9,"name":"谭松韵","profile_path":"/p.jpg","known_for_department":"Acting",
             "gender":1,"birthday":"1990-05-31","place_of_birth":"Luzhou, Sichuan, China",
             "also_known_as":["Seven Tan","小谭","Seven Tan"],"biography":"简介",
             "images":{"profiles":[{"file_path":"/1.jpg"},{"file_path":"/1.jpg"},{"file_path":"/2.jpg"}]}}"""), image)
        assertEquals("女性", person?.genderLabel)
        assertEquals(listOf("Seven Tan", "小谭"), person?.alsoKnownAs)
        assertEquals(2, person?.photos?.size)
        assertNull(TitleDetailRepository.parseTmdbPerson(obj("""{"id":0,"name":""}"""), image))
        assertEquals("", TitleDetailRules.genderLabel(0))
        assertEquals("男性", TitleDetailRules.genderLabel(2))
    }

    @Test
    fun `合并透传TMDB身份季集与功能键状态`() {
        val tmdb = ExternalDetail(
            source = "TMDB", title = "兰香如故", tmdbId = 42, tmdbMediaType = "tv",
            tagline = "标语", overview = "TMDB简介",
            seasons = listOf(TmdbSeasonInfo(1, "第 1 季", 47)),
            cast = listOf(CastMember("谭松韵", "沈嘉兰", personId = 9)),
            crew = listOf(CastMember("黄颖湘", "Director", personId = 1)),
            rating = RatingInfo("TMDB", 7.6, 16),
        )
        val merged = TitleDetailRules.merge(Vod(vodName = "兰香如故"), null, tmdb)
        assertEquals(42, merged.tmdbId)
        assertEquals("tv", merged.tmdbMediaType)
        assertEquals(47, merged.tmdbSeasons.single().episodeCount)
        assertEquals(9, merged.tmdbCast.single().personId)
        assertEquals(TitleDetailRules.TmdbEntryState.MATCHED,
            TitleDetailRules.tmdbEntryState(merged, tmdbConfigured = true))
        assertEquals("TMDB 详情 · 7.6",
            TitleDetailRules.tmdbEntryLabel(TitleDetailRules.TmdbEntryState.MATCHED, 7.6))

        val unmatched = TitleDetailRules.merge(Vod(vodName = "无名"), null, null)
        assertEquals(TitleDetailRules.TmdbEntryState.NOT_CONFIGURED,
            TitleDetailRules.tmdbEntryState(unmatched, tmdbConfigured = false))
        assertEquals(TitleDetailRules.TmdbEntryState.NOT_MATCHED,
            TitleDetailRules.tmdbEntryState(unmatched, tmdbConfigured = true))
        assertEquals("TMDB 详情 · 未配置",
            TitleDetailRules.tmdbEntryLabel(TitleDetailRules.TmdbEntryState.NOT_CONFIGURED, null))
    }

    @Test
    fun `图片候选链去空去重保序`() {
        assertEquals(
            listOf("https://image.tmdb.org/a.jpg", "https://img9.doubanio.com/b.jpg"),
            TitleDetailRules.imageCandidates(
                " https://image.tmdb.org/a.jpg ", "", "https://image.tmdb.org/a.jpg",
                "https://img9.doubanio.com/b.jpg"),
        )
        assertEquals(emptyList<String>(), TitleDetailRules.imageCandidates("", "  "))
    }

    @Test
    fun `后续季年份不假阴性且同名异片按倾向评分`() {
        // 第3季站点年份2024、TMDB首播2020：可信；电影版同名淘汰。
        assertTrue(TitleDetailRules.tmdbYearOk(2024, 2020, 3, "tv"))
        assertTrue(!TitleDetailRules.tmdbYearOk(2024, 2020, 1, "tv"))
        assertTrue(!TitleDetailRules.tmdbYearOk(2024, 2026, 3, "tv"))
        val tvScore = TitleDetailRules.tmdbMatchScore(
            "兰香如故", listOf("兰香如故"), "tv", 2024, 2020, 3, preferTv = true)
        val movieScore = TitleDetailRules.tmdbMatchScore(
            "兰香如故", listOf("兰香如故"), "movie", 2024, 2024, 3, preferTv = true)
        assertTrue(tvScore >= 0)
        assertEquals(-1, movieScore)
        // 年份精确+媒体倾向胜过年份差1的同名条目。
        val exact = TitleDetailRules.tmdbMatchScore(
            "片", listOf("片"), "movie", 2024, 2024, null, preferTv = false)
        val offByOne = TitleDetailRules.tmdbMatchScore(
            "片", listOf("片"), "movie", 2024, 2023, null, preferTv = false)
        assertTrue(exact > offByOne)
        assertEquals(-1, TitleDetailRules.tmdbMatchScore(
            "片", listOf("另一部"), "movie", 2024, 2024, null, preferTv = false))
    }

    @Test
    fun `enrich缓存键区分类型与配置且全空短缓存`() {
        val movie = Vod(vodName = "同名", vodYear = "2024", typeName = "电影")
        val tv = Vod(vodName = "同名", vodYear = "2024", typeName = "电视剧")
        val config = DiscoverConfig(token = "a")
        assertTrue(TitleDetailRepository.enrichCacheKey(movie, config) !=
            TitleDetailRepository.enrichCacheKey(tv, config))
        assertTrue(TitleDetailRepository.enrichCacheKey(movie, config) !=
            TitleDetailRepository.enrichCacheKey(movie, config.copy(token = "b")))
        assertTrue(TitleDetailRepository.enrichCacheKey(movie, config) !=
            TitleDetailRepository.enrichCacheKey(movie, config.copy(tmdbEnabled = false)))
        assertEquals(300_000L, TitleDetailRepository.cacheTtlMs(null, null))
        assertTrue(TitleDetailRepository.cacheTtlMs(
            ExternalDetail(source = "豆瓣"), null) > 300_000L)
    }

    @Test
    fun `空分区引导三态分开`() {
        assertTrue(TitleDetailRules.tmdbEmptyHint(
            TitleDetailRules.TmdbEntryState.NOT_CONFIGURED, "季集").contains("设置"))
        assertTrue(TitleDetailRules.tmdbEmptyHint(
            TitleDetailRules.TmdbEntryState.NOT_MATCHED, "演职人员").contains("未匹配"))
        assertTrue(TitleDetailRules.tmdbEmptyHint(
            TitleDetailRules.TmdbEntryState.MATCHED, "剧照").contains("暂未提供"))
    }

    @Test
    fun `补齐进行中不误报未匹配`() {
        val unmatched = TitleDetailRules.merge(Vod(vodName = "无名"), null, null)
        // enrich 还在路上：LOADING，不是 NOT_MATCHED。
        assertEquals(TitleDetailRules.TmdbEntryState.LOADING,
            TitleDetailRules.tmdbEntryState(unmatched, tmdbConfigured = true, enriching = true))
        // 未配置不等待补齐。
        assertEquals(TitleDetailRules.TmdbEntryState.NOT_CONFIGURED,
            TitleDetailRules.tmdbEntryState(unmatched, tmdbConfigured = false, enriching = true))
        assertTrue(TitleDetailRules.tmdbEntryLabel(
            TitleDetailRules.TmdbEntryState.LOADING, null).contains("匹配中"))
        assertTrue(TitleDetailRules.tmdbEmptyHint(
            TitleDetailRules.TmdbEntryState.LOADING, "季集").contains("正在匹配"))
    }
}
