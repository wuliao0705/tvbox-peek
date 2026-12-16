package dev.yingzhou.app.recommendation

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Plain app/src/test JVM tests: parser fixtures and real OkHttp Request construction; no Android runtime. */
class DiscoverRepositoryTest {
    private fun repository(config: DiscoverConfig = DiscoverConfig()) = DiscoverRepository(
        Files.createTempDirectory("discover-test").toFile(), config, DiscoverRepository.publicClient()
    )

    @Test fun `douban fixture preserves provider id year kind date and source`() {
        val item = DiscoverRepository.parseDouban(
            """{"subject_collection_items":[{"id":"123","title":"示例片","year":"2025","card_subtitle":"2025 / 中国大陆 / 剧情 科幻","pic":{"large":"https://img.example/p.jpg"},"rating":{"value":8.1},"comment":"简介"}]}""",
            DiscoverKind.MOVIE,
        ).single()
        assertEquals("douban", item.provider); assertEquals("123", item.providerId)
        assertEquals("2025", item.year); assertEquals("2025", item.date)
        assertEquals(DiscoverKind.MOVIE, item.kind); assertTrue(item.sourceUrl.contains("123"))
    }

    @Test fun `bangumi fixture keeps animation date and calendar day`() {
        val item = DiscoverRepository.parseBangumi(
            """[{"weekday":{"id":2,"cn":"星期一"},"items":[{"id":9,"name":"Anime","name_cn":"动画","air_date":"2025-01-06","summary":"S","images":{"large":"https://img.example/a.jpg"},"rating":{"score":8.0}}]}]""",
        ).single()
        assertEquals("bangumi", item.provider); assertEquals(DiscoverKind.ANIMATION, item.kind)
        assertEquals("2025-01-06", item.date); assertEquals(2, item.calendarDay)
    }

    @Test fun `netflix official TSV parser uses latest week without affecting other feeds`() {
        val tsv = "week\tcategory\tweekly_rank\tshow_title\tseason_title\n2025-01-05\tTV (English)\t1\tOld\tS1\n2025-01-12\tFilms (English)\t2\tNew Film\t"
        val rows = DiscoverRepository.parseNetflix(tsv)
        assertEquals(1, rows.size); assertEquals("New Film", rows.single().title)
        assertEquals(DiscoverKind.MOVIE, rows.single().kind); assertEquals("2025-01-12", rows.single().date)
        assertTrue(rows.single().sourceUrl.contains("netflix.com/tudum/top10"))
        assertTrue(repository().feedKeys().contains("netflix"))
    }

    @Test fun `tmdb fixture maps media date genre and stable keys`() {
        val rows = repository().parseTmdbList(
            """{"results":[{"id":44,"media_type":"tv","name":"剧","original_name":"Show","first_air_date":"2024-03-01","genre_ids":[16],"vote_average":8.2,"poster_path":"/p.jpg"}]}""",
        )
        val item = rows.single(); assertEquals(44, item.tmdbId); assertEquals(DiscoverKind.ANIMATION, item.kind)
        assertEquals("2024-03-01", item.date); assertEquals("tv", item.mediaType)
        assertEquals("tmdb:tv:44", item.key)
    }

    @Test fun `tmdb detail lists seasons without eagerly duplicating episodes`() {
        val repo = repository()
        val title = DiscoverTitle("tmdb:tv:44", "tmdb", "44", "剧", tmdbId = 44, mediaType = "tv")
        val data = com.google.gson.JsonParser.parseString(
            """{"id":44,"name":"剧","first_air_date":"2024-03-01","status":"Returning Series","seasons":[{"season_number":1,"name":"第一季","episode_count":8,"air_date":"2024-03-01","poster_path":"/s.jpg"}],"aggregate_credits":{"cast":[{"name":"演员","character":"角色"}]}}""",
        ).asJsonObject
        val detail = repo.parseTmdbDetail(data, title, title)
        assertEquals(1, detail.seasons.size); assertEquals(8, detail.seasons.single().episodes)
        assertTrue(detail.seasons.single().episodeDetails.isEmpty()); assertEquals("Returning Series", detail.status)
        assertEquals("演员", detail.cast.single().name)
    }

    @Test fun `season fixture parses episode details only when requested`() {
        val season = repository().parseTmdbSeason(com.google.gson.JsonParser.parseString(
            """{"season_number":2,"name":"第二季","air_date":"2025-02-01","episodes":[{"episode_number":1,"name":"开端","air_date":"2025-02-01","overview":"简介","still_path":"/e.jpg","vote_average":7.6}]}""",
        ).asJsonObject)
        assertEquals(2, season.number); assertEquals(1, season.episodes)
        assertEquals("开端", season.episodeDetails.single().name)
        assertEquals("2025-02-01", season.episodeDetails.single().airDate)
        assertEquals("7.6", season.episodeDetails.single().rating)
    }

    @Test fun `missing token hides TMDB feeds and detail season stay optional`() = runBlocking {
        val repo = repository(DiscoverConfig(token = ""))
        assertFalse(repo.feedKeys().any { it.startsWith("tmdb-") })
        // 豆瓣搜索免 token（见 searchPage），无 token 不再等于搜索为空；只验空白查询不发请求直接返回空。
        assertTrue(repo.search("  ").isEmpty())
        val title = DiscoverTitle("x", "douban", "1", "片名")
        assertTrue(repo.detail(title).error.contains("TMDB"))
        assertNull(repo.season(title.copy(mediaType = "tv", tmdbId = 4), 1))
    }

    @Test fun `authorization is confined to explicitly configured HTTPS API origin`() {
        val repo = repository(DiscoverConfig(apiBase = "https://catalog.example:8443/custom/api", token = "not-used"))
        val authorized = repo.buildRequest("https://catalog.example:8443/3/tv/44", bearer = "test-token")
        assertEquals("Bearer test-token", authorized.header("Authorization"))
        val publicRequest = repo.buildRequest("https://m.douban.com/rexxar/api", "https://movie.douban.com/")
        assertNull(publicRequest.header("Authorization")); assertEquals("https://movie.douban.com/", publicRequest.header("Referer"))
        assertThrows(IllegalArgumentException::class.java) {
            repo.buildRequest("https://elsewhere.example/3/tv/44", bearer = "test-token")
        }
        assertThrows(IllegalArgumentException::class.java) {
            repo.buildRequest("http://catalog.example:8443/3/tv/44", bearer = "test-token")
        }
    }

    @Test fun `tmdb integration switch off hides tmdb feeds even with token`() {
        val off = repository(DiscoverConfig(token = "t", tmdbEnabled = false))
        assertFalse(off.feedKeys().any { it.startsWith("tmdb-") })
        val on = repository(DiscoverConfig(token = "t", tmdbEnabled = true))
        assertTrue(on.feedKeys().any { it.startsWith("tmdb-") })
    }

    @Test fun `proxy one confines bearer to alternate official host`() {
        val repo = repository(DiscoverConfig(token = "t", proxy = TmdbProxy.PROXY1))
        val authorized = repo.buildRequest("https://api.tmdb.org/3/trending/all/week", bearer = "test-token")
        assertEquals("Bearer test-token", authorized.header("Authorization"))
        assertThrows(IllegalArgumentException::class.java) {
            repo.buildRequest("https://api.themoviedb.org/3/trending/all/week", bearer = "test-token")
        }
    }

    @Test fun `cache config isolation has no token or raw proxy address`() {
        val firstRoot = Files.createTempDirectory("discover-test-root").toFile()
        val secondRoot = Files.createTempDirectory("discover-test-root").toFile()
        val first = DiscoverRepository(firstRoot, DiscoverConfig(apiBase = "https://proxy-one.example/tmdb", token = "cache-secret"), DiscoverRepository.publicClient())
        val sameConfigNewToken = DiscoverRepository(secondRoot, DiscoverConfig(apiBase = "https://proxy-one.example/tmdb", token = "rotated"), DiscoverRepository.publicClient())
        val changedBase = DiscoverRepository(Files.createTempDirectory("discover-test-root").toFile(), DiscoverConfig(apiBase = "https://proxy-two.example/tmdb", token = "cache-secret"), DiscoverRepository.publicClient())
        val a = first.cacheFile("tmdb-trending").name
        assertEquals(a, sameConfigNewToken.cacheFile("tmdb-trending").name)
        assertNotEquals(a, changedBase.cacheFile("tmdb-trending").name)
        assertFalse(a.contains("cache-secret")); assertFalse(a.contains("proxy-one.example"))
    }
}
