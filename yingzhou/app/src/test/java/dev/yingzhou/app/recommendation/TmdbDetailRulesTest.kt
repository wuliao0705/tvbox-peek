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

    @Test
    fun `豆瓣演员按姓名解析-代表作重合胜过同名高知名度`() {
        val candidates = TitleDetailRepository.parsePersonSearch(obj("""
            {"results":[
              {"id":11,"name":"张伟","profile_path":"/a.jpg","known_for_department":"Acting",
               "popularity":90.0,"known_for":[{"title":"别的片","media_type":"movie"}]},
              {"id":22,"name":"张伟","profile_path":"/b.jpg","known_for_department":"Acting",
               "popularity":3.0,"known_for":[{"name":"兰香如故","media_type":"tv"}]},
              {"id":33,"name":"毫不相干","popularity":99.0,"known_for":[]}
            ]}"""), image)
        assertEquals(3, candidates.size)
        assertEquals(listOf("兰香如故"), candidates[1].knownForTitles)
        val ranked = TitleDetailRules.rankPersonCandidates(candidates, "张伟", "兰香如故 第1季")
        // 毫不相干被淘汰；代表作与当前作品重合的真身排第一且不算难分。
        assertEquals(listOf(22, 11), ranked.map { it.first.id })
        assertTrue(!TitleDetailRules.personPickAmbiguous(ranked, "兰香如故"))
    }

    @Test
    fun `同名难分与无匹配不猜`() {
        val twins = listOf(
            TmdbPersonCandidate(1, "李娜", "/a.jpg", "Acting", 5.0, listOf("甲片")),
            TmdbPersonCandidate(2, "李娜", "/b.jpg", "Acting", 4.0, listOf("乙片")),
        )
        val ranked = TitleDetailRules.rankPersonCandidates(twins, "李娜", "丙片")
        assertTrue(TitleDetailRules.personPickAmbiguous(ranked, "丙片"))
        // 知名度悬殊（真明星 vs 路人同名）不算难分。
        val star = listOf(
            TmdbPersonCandidate(1, "李娜", "/a.jpg", "Acting", 95.0, listOf("甲片")),
            TmdbPersonCandidate(2, "李娜", "", "", 0.1, emptyList()),
        )
        assertTrue(!TitleDetailRules.personPickAmbiguous(
            TitleDetailRules.rankPersonCandidates(star, "李娜", "丙片"), "丙片"))
        // 姓名毫不相干全部淘汰；外国名分隔符差异可匹配。
        assertTrue(TitleDetailRules.rankPersonCandidates(twins, "王强", "").isEmpty())
        assertTrue(TitleDetailRules.personCandidateScore(
            TmdbPersonCandidate(9, "小罗伯特唐尼", "/x.jpg", "Acting", 50.0),
            "小罗伯特·唐尼", "") > 0)
    }

    @Test
    fun `作品归一合并角色去重排序封顶与页签`() {
        val works = TitleDetailRules.normalizePersonWorks(listOf(
            PersonWork("同作", "2024", "", "主角", "movie", 7.0, 10.0, id = 5, voteCount = 100),
            PersonWork("同作", "", "https://img/p.jpg", "Director", "movie", 8.0, 30.0, id = 5, voteCount = 200),
            PersonWork("热剧", "2025", "", "配角", "tv", 8.5, 99.0, id = 6),
            PersonWork("无类型", "2020", "", "", "", 0.0, 1.0),
            PersonWork("访谈节目", "2023", "", "Self", "person", 0.0, 500.0, id = 7),
            PersonWork("", "2023", "", "", "movie", 0.0, 500.0, id = 8),
        ))
        assertEquals(listOf("热剧", "同作", "无类型"), works.map { it.title })
        assertEquals("主角 / Director", works[1].character)
        assertEquals("https://img/p.jpg", works[1].poster)
        assertEquals("2024", works[1].year)
        assertEquals(8.0, works[1].rating, 0.001)
        assertEquals("主角 / 导演", TitleDetailRules.workRoleLabel(works[1]))
        assertEquals("2025 · 剧集 · 8.5", TitleDetailRules.workMetaLabel(works[0]))
        assertEquals(listOf("同作"),
            TitleDetailRules.worksForTab(works, 1).map { it.title })
        assertEquals(listOf("热剧"),
            TitleDetailRules.worksForTab(works, 2).map { it.title })
        assertEquals(3, TitleDetailRules.worksForTab(works, 0).size)
        val many = (1..80).map { PersonWork("片$it", "2020", popularity = it.toDouble(), id = it) }
        assertEquals(60, TitleDetailRules.normalizePersonWorks(many).size)
    }

    @Test
    fun `combinedCredits解析带id评分人数且电影剧集齐全`() {
        val person = TitleDetailRepository.parseTmdbPerson(obj("""
            {"id":9,"name":"谭松韵","combined_credits":{
              "cast":[{"id":101,"title":"电影甲","release_date":"2024-01-01","media_type":"movie",
                       "character":"女主","poster_path":"/m.jpg","vote_average":8.1,
                       "vote_count":1234,"popularity":20.0}],
              "crew":[{"id":102,"name":"剧集乙","first_air_date":"2025-01-01","media_type":"tv",
                       "job":"Director","vote_average":7.2,"vote_count":88,"popularity":30.0}]}}"""), image)
        assertEquals(2, person?.works?.size)
        assertEquals(102, person?.works?.get(0)?.id)
        assertEquals("tv", person?.works?.get(0)?.mediaType)
        assertEquals(1234, person?.works?.get(1)?.voteCount)
        assertEquals("女主", person?.works?.get(1)?.character)
    }

    @Test
    fun `人物失败三态文案与生卒领域标签`() {
        assertTrue(TitleDetailRules.personLookupHint(
            PersonLookupFailure.NOT_CONFIGURED, "张伟").second.contains("配置 TMDB"))
        assertTrue(TitleDetailRules.personLookupHint(
            PersonLookupFailure.NO_MATCH, "张伟").first.contains("未匹配"))
        assertTrue(TitleDetailRules.personLookupHint(
            PersonLookupFailure.AMBIGUOUS, "张伟").second.contains("张冠李戴"))
        assertTrue(TitleDetailRules.personLookupHint(
            PersonLookupFailure.NETWORK, "张伟").first.contains("失败"))
        assertEquals("演员", TitleDetailRules.departmentLabel("Acting"))
        assertEquals("导演", TitleDetailRules.departmentLabel("Directing"))
        assertEquals("35 岁",
            TitleDetailRules.lifespanLabel("1990-05-31", "", "2025-12-17"))
        assertEquals("34 岁",
            TitleDetailRules.lifespanLabel("1990-05-31", "", "2025-01-01"))
        assertEquals("享年 70 岁",
            TitleDetailRules.lifespanLabel("1950-01-01", "2020-06-01", "2025-01-01"))
        assertEquals("", TitleDetailRules.lifespanLabel("", "", "2025-01-01"))
        assertTrue(TitleDetailRules.biographyNeedsExpand("字".repeat(221)))
        assertTrue(!TitleDetailRules.biographyNeedsExpand("短简介"))
    }
}
