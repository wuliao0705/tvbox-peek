package dev.yingzhou.app.recommendation

import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 详情补齐纯逻辑单测：匹配严格性、合并优先级、豆瓣解析。
 * 注意：交付环境无 JDK，这些用例未实际执行（同 ModelsTest 说明），云端构建时跑。
 */
class TitleDetailRulesTest {

    private fun candidate(id: String, type: String, title: String, year: String = "") =
        DoubanCandidate(id, type, title, year)

    @Test
    fun `标题归一化与主标题剥离季和画质噪声`() {
        assertEquals("流浪地球", TitleDetailRules.baseTitle("流浪地球 4K"))
        assertEquals("庆余年", TitleDetailRules.baseTitle("庆余年 第二季"))
        assertEquals("庆余年", TitleDetailRules.baseTitle("庆余年 Season 2"))
        assertEquals(2, TitleDetailRules.seasonOf("庆余年第二季"))
        assertEquals(2, TitleDetailRules.seasonOf("庆余年 第2季"))
        assertEquals(1, TitleDetailRules.seasonOf("某剧 S01E03"))
        assertNull(TitleDetailRules.seasonOf("流浪地球"))
        assertEquals("thewanderingearth", TitleDetailRules.normalizeTitle("The Wandering Earth!"))
        assertEquals(2019, TitleDetailRules.yearOf("2019-2020"))
        assertNull(TitleDetailRules.yearOf(""))
    }

    @Test
    fun `豆瓣匹配按年份与季号消歧`() {
        val candidates = listOf(
            candidate("1", "movie", "流浪地球", "2019"),
            candidate("2", "movie", "流浪地球2", "2023"),
        )
        assertEquals("1", TitleDetailRules.pickDoubanMatch(candidates, "流浪地球", "2019")?.id)

        val seasons = listOf(
            candidate("s1", "tv", "庆余年 第一季", "2019"),
            candidate("s2", "tv", "庆余年 第二季", "2024"),
        )
        // 站点无季号 + 年份指向第一季
        assertEquals("s1", TitleDetailRules.pickDoubanMatch(seasons, "庆余年", "2019", true)?.id)
        // 站点写明第二季
        assertEquals("s2", TitleDetailRules.pickDoubanMatch(seasons, "庆余年第二季", "2024", true)?.id)
        // 站点第二季但候选只有无季号条目：不猜
        assertNull(
            TitleDetailRules.pickDoubanMatch(
                listOf(candidate("x", "tv", "庆余年", "2019")), "庆余年第二季", "2024", true,
            )
        )
    }

    @Test
    fun `匹配不到或同分多条时返回空只显示站点数据`() {
        // 年份相差超过 1 年淘汰
        assertNull(
            TitleDetailRules.pickDoubanMatch(
                listOf(candidate("1", "movie", "同名片", "2001")), "同名片", "2024",
            )
        )
        // 年份差 1 年可接受（首播与站点标注常差一年）
        assertEquals(
            "1",
            TitleDetailRules.pickDoubanMatch(
                listOf(candidate("1", "movie", "同名片", "2023")), "同名片", "2024",
            )?.id,
        )
        // 同分多条不同条目不猜
        assertNull(
            TitleDetailRules.pickDoubanMatch(
                listOf(
                    candidate("1", "movie", "同名片", "2024"),
                    candidate("2", "movie", "同名片", "2024"),
                ),
                "同名片", "2024",
            )
        )
        // 主标题不完全相等不匹配（续集不冒充原片）
        assertNull(
            TitleDetailRules.pickDoubanMatch(
                listOf(candidate("2", "movie", "流浪地球2", "2023")), "流浪地球", "2023",
            )
        )
    }

    @Test
    fun `站点字段优先外部只补空缺`() {
        val vod = Vod(
            vodName = "流浪地球", vodPic = "site.jpg", vodYear = "2019",
            vodContent = "站点简介", vodActor = "吴京/屈楚萧", vodScore = "7.0",
        )
        val douban = ExternalDetail(
            source = "豆瓣", poster = "douban.jpg", overview = "豆瓣简介",
            rating = RatingInfo("豆瓣", 7.9, 2_064_818),
            cast = listOf(CastMember("吴京", "刘培强", "wu.jpg")),
            comments = listOf(CommentInfo("用户", text = "好看")),
        )
        val merged = TitleDetailRules.merge(vod, douban, null)
        assertEquals("site.jpg", merged.poster)
        assertEquals("站点简介", merged.overview)
        assertEquals(listOf("豆瓣"), merged.matchedSources)
        assertEquals(7.9, merged.ratings.single().score, 0.001)
        assertEquals("刘培强", merged.cast.single().role)
        assertEquals(1, merged.comments.size)
    }

    @Test
    fun `无外部匹配时只剩站点数据且不编造`() {
        val vod = Vod(vodName = "无名片", vodActor = "甲、乙", vodDirector = "丙", vodDoubanScore = "8.1")
        val merged = TitleDetailRules.merge(vod, null, null)
        assertTrue(merged.matchedSources.isEmpty())
        assertTrue(merged.comments.isEmpty() && merged.stills.isEmpty() && merged.trailers.isEmpty())
        assertEquals(listOf("甲", "乙"), merged.cast.map { it.name })
        assertEquals(listOf("丙"), merged.directors)
        assertEquals("豆瓣", merged.ratings.single().source)
        assertEquals(8.1, merged.ratings.single().score, 0.001)
        // 0 分/垃圾分数视为无分
        assertNull(TitleDetailRules.parseScore("0"))
        assertNull(TitleDetailRules.parseScore("暂无"))
        assertNull(TitleDetailRules.parseScore("99"))
    }

    @Test
    fun `TMDB backdrop 优先于站点横图与豆瓣`() {
        val vod = Vod(vodName = "片", vodBackdrop = "site-wide.jpg")
        val douban = ExternalDetail(source = "豆瓣", backdrop = "douban-wide.jpg")
        val tmdb = ExternalDetail(source = "TMDB", backdrop = "tmdb-wide.jpg")
        assertEquals("tmdb-wide.jpg", TitleDetailRules.merge(vod, douban, tmdb).backdrop)
        assertEquals("site-wide.jpg", TitleDetailRules.merge(vod, douban, null).backdrop)
    }

    @Test
    fun `豆瓣搜索候选与详情解析`() {
        val candidates = TitleDetailRepository.parseDoubanCandidates(
            """{"items":[
              {"target_type":"tv","target_id":"25853071","target":{"id":"25853071","title":"庆余年 第一季","year":"2019"}},
              {"target_type":"book","target":{"id":"1","title":"书","year":"2020"}}
            ]}"""
        )
        assertEquals(1, candidates.size)
        assertEquals("tv", candidates.single().type)

        val detail = TitleDetailRepository.parseDoubanDetail(
            detailText = """{"title":"流浪地球","year":"2019","intro":"简介","genres":["科幻"],
              "countries":["中国大陆"],"durations":["125分钟"],
              "rating":{"value":7.9,"count":2064818},
              "directors":[{"name":"郭帆"}],"actors":[{"name":"吴京"}],
              "pic":{"large":"https://img.example/p.jpg"},
              "trailers":[{"title":"预告片","cover_url":"https://img.example/t.jpg",
                "video_url":"https://vt.example/t.mp4","runtime":"0:02:08"}]}""",
            celebritiesText = """{"directors":[{"name":"郭帆"}],
              "actors":[{"name":"吴京","character":"饰 刘培强",
                "avatar":{"large":"https://img.example/wu.jpg"}}]}""",
            photosText = """{"photos":[{"description":"剧照一","image":{
              "large":{"url":"https://img.example/l.jpg"},"normal":{"url":"https://img.example/m.jpg"}}}]}""",
            interestsText = """{"interests":[{"comment":"好看","create_time":"2019-02-05 16:29:48",
              "vote_count":6523,"rating":{"value":4},
              "user":{"name":"影迷","avatar":"https://img.example/a.jpg"}}]}""",
        )
        assertEquals(7.9, detail.rating!!.score, 0.001)
        assertEquals(2_064_818, detail.rating!!.count)
        assertEquals("刘培强", detail.cast.single().role)
        assertEquals("https://img.example/wu.jpg", detail.cast.single().photo)
        assertEquals("125分钟", detail.duration)
        assertEquals("https://vt.example/t.mp4", detail.trailers.single().url)
        assertEquals("https://img.example/l.jpg", detail.stills.single().full)
        assertEquals(4, detail.comments.single().stars)
        assertEquals("2019-02-05 16:29", detail.comments.single().time)
    }

    @Test
    fun `豆瓣分区缺失时降级为空不抛错`() {
        val detail = TitleDetailRepository.parseDoubanDetail(
            """{"title":"片","actors":[{"name":"甲"}]}""", null, "not-json", null,
        )
        assertEquals(listOf("甲"), detail.cast.map { it.name })
        assertTrue(detail.stills.isEmpty() && detail.comments.isEmpty())
        assertNull(detail.rating)
    }

    @Test fun doubanCommentsAndReviewsParse() {
        val comments = TitleDetailRepository.parseDoubanComments(
            """{"total":1234,"interests":[{"comment":"好看","rating":{"value":4},
            "user":{"name":"甲","avatar":"https://img.example.com/a.jpg"},
            "create_time":"2026-01-02 03:04:05","vote_count":9}]}""")
        assertEquals(1, comments.size)
        assertEquals("甲", comments[0].author)
        assertEquals(4, comments[0].stars)
        val reviews = TitleDetailRepository.parseDoubanReviews(
            """{"reviews":[{"title":"长评标题","abstract":"摘要正文",
            "author":{"name":"乙"},"rating":{"value":5},
            "useful_count":42,"sharing_url":"https://movie.douban.com/review/1/"}]}""")
        assertEquals(1, reviews.size)
        assertEquals("长评标题", reviews[0].title)
        assertEquals(42, reviews[0].votes)
        assertTrue(TitleDetailRepository.parseDoubanReviews(null).isEmpty())
        assertTrue(TitleDetailRepository.parseDoubanReviews("{bad").isEmpty())
    }

    @Test fun starDistributionParseDefensive() {
        val obj = com.google.gson.JsonParser.parseString(
            """{"star_distribution":{"5":50,"4":30,"3":10,"2":6,"1":4}}""").asJsonObject
        assertEquals(listOf(50.0, 30.0, 10.0, 6.0, 4.0),
            TitleDetailRepository.parseStarDistribution(obj))
        assertTrue(TitleDetailRepository.parseStarDistribution(null).isEmpty())
        val empty = com.google.gson.JsonParser.parseString(
            """{"value":7.9,"count":100}""").asJsonObject
        assertTrue(TitleDetailRepository.parseStarDistribution(empty).isEmpty())
    }

    @Test fun personWorksParseDedupeAndSort() {
        val data = com.google.gson.JsonParser.parseString(
            """{"id":7,"name":"演员甲","combined_credits":{
              "cast":[
                {"title":"旧片","release_date":"2020-01-01","media_type":"movie",
                 "character":"主角","poster_path":"/a.jpg","vote_average":8.1,"popularity":10.0},
                {"name":"热剧","first_air_date":"2025-02-03","media_type":"tv",
                 "character":"配角","popularity":99.0},
                {"title":"旧片","release_date":"2020-06-01","media_type":"movie",
                 "character":"主角","popularity":50.0},
                {"title":"","popularity":1000.0}],
              "crew":[{"title":"导演作","release_date":"2024-01-01","media_type":"movie",
                 "job":"Director","popularity":20.0}]}}""").asJsonObject
        val person = TitleDetailRepository.parseTmdbPerson(data) { path, _ ->
            if (path.isBlank()) "" else "https://img.example$path"
        }!!
        // 同作重复行合并取最高热度（旧片 50 > 导演作 20），不再保留首行低热度排序。
        assertEquals(listOf("热剧", "旧片", "导演作"), person.works.map { it.title })
        assertEquals("2025", person.works[0].year)
        assertEquals("配角", person.works[0].character)
        assertEquals("Director", person.works[2].character)
        assertEquals("https://img.example/a.jpg", person.works[1].poster)
    }

    @Test fun tmdbEnhanceAndRatingSourceGateMerge() {
        val vod = Vod(vodName = "片", vodPic = "", vodScore = "6.0",
            vodActor = "站内演员")
        val tmdb = ExternalDetail(source = "TMDB", poster = "tmdb.jpg",
            backdrop = "bg.jpg", cast = listOf(CastMember("TMDB演员")),
            rating = RatingInfo("TMDB", 8.0),
            stills = listOf(StillImage("t", "f")),
            trailers = listOf(TrailerInfo("预告", url = "https://x")),
            keywords = listOf("悬疑"), certification = "PG-13")
        val douban = ExternalDetail(source = "豆瓣",
            rating = RatingInfo("豆瓣", 7.0))
        val off = TitleDetailRules.merge(vod, douban, tmdb,
            RatingSource.SITE_ONLY,
            TmdbEnhanceToggles(poster = false, backdrop = false,
                stills = false, trailer = false, cast = false))
        assertEquals("", off.poster); assertEquals("", off.backdrop)
        assertTrue(off.stills.isEmpty()); assertTrue(off.trailers.isEmpty())
        assertEquals("站内演员", off.cast[0].name)
        assertEquals(listOf("站点"), off.ratings.map { it.source })
        assertEquals(listOf("悬疑"), off.keywords)
        val both = TitleDetailRules.merge(vod, douban, tmdb)
        assertEquals(listOf("豆瓣", "TMDB"), both.ratings.map { it.source })
        assertEquals("tmdb.jpg", both.poster)
        val tmdbFirst = TitleDetailRules.merge(vod, douban, tmdb,
            RatingSource.TMDB_FIRST)
        assertEquals(listOf("TMDB"), tmdbFirst.ratings.map { it.source })
    }

    @Test fun tmdbNewAppendFieldsParse() {
        val data = com.google.gson.JsonParser.parseString(
            """{"keywords":{"results":[{"name":"悬疑"},{"name":"悬疑"}]},
              "watch/providers":{"results":{"CN":{"flatrate":[
                {"provider_name":"平台甲"}],"rent":[{"provider_name":"平台乙"}]}}},
              "content_ratings":{"results":[
                {"iso_3166_1":"US","rating":"TV-MA"},
                {"iso_3166_1":"TW","rating":"輔12"}]},
              "next_episode_to_air":{"season_number":2,"episode_number":5,
                "air_date":"2026-01-03","name":"新集"}}""").asJsonObject
        assertEquals(listOf("悬疑"),
            TitleDetailRepository.parseTmdbKeywords(data, "tv"))
        assertEquals(listOf("平台甲", "平台乙"),
            TitleDetailRepository.parseTmdbWatchProviders(data, "CN"))
        assertTrue(TitleDetailRepository
            .parseTmdbWatchProviders(data, "JP").isEmpty())
        assertEquals("輔12", TitleDetailRepository
            .parseTmdbCertification(data, "tv", "CN"))
        assertEquals("第2季第5集 · 2026-01-03 · 新集",
            TitleDetailRepository.parseTmdbNextEpisode(data))
    }

    @Test fun explicitPlatformRatingsOnlyWhenWritten() {
        val ratings = TitleDetailRules.explicitPlatformRatings(
            "IMDb 8.5 · 烂番茄 92% · Metacritic 81")
        assertEquals(listOf("IMDb", "烂番茄", "Metacritic"),
            ratings.map { it.source })
        assertEquals(9.2, ratings[1].score, 0.001)
        assertTrue(TitleDetailRules.explicitPlatformRatings("高清独播").isEmpty())
    }
}
