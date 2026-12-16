package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuAggregateTest {

    @Test fun cleanAndEpisodeParse() {
        assertEquals("庆余年 第二季", DanmakuMatcher.cleanTitle("庆余年 第二季 2024 1080p WEB-DL"))
        assertEquals(5, DanmakuMatcher.episodeNumber("S01E05"))
        assertEquals(12, DanmakuMatcher.episodeNumber("第十二集"))
        assertEquals(3, DanmakuMatcher.episodeNumber("EP03"))
        assertEquals(2, DanmakuMatcher.seasonNumber("第二季 第1集"))
    }

    @Test fun scorePrefersSameEpisode() {
        val good = DanmakuMatcher.score("庆余年", "第5集", "庆余年 - 第5集")
        val bad = DanmakuMatcher.score("庆余年", "第5集", "庆余年 - 第6集")
        assertTrue(good > 0)
        assertTrue(good > bad)
    }

    @Test fun prefsDensityAndOffset() {
        val comments = (0 until 10).map { DanmakuComment(it * 1000L, "c$it") }
        val thinned = DanmakuPrefs(density = 0.5f).apply(comments)
        assertEquals(5, thinned.size)
        val shifted = DanmakuPrefs(offsetSec = -2).apply(comments)
        assertEquals(8, shifted.size)
        assertEquals(0L, shifted[0].timeMs)
        assertTrue(DanmakuPrefs(enabled = false).apply(comments).isEmpty())
    }

    @Test fun danmuApiUrlsAndCandidates() {
        assertEquals(
            "https://danmu.example.com/prefix",
            DanmuApi.normalizeBase("danmu.example.com/prefix/api/v2/"),
        )
        assertEquals("http://localhost:9321",
            DanmuApi.normalizeBase("http://localhost:9321/"))
        assertEquals("https://127.0.0.1:9321",
            DanmuApi.normalizeBase("127.0.0.1:9321"))
        assertEquals("", DanmuApi.normalizeBase("notahost"))
        assertEquals("https://danmu.example.com/prefix",
            DanmuApi.normalizeBase("danmu.example.com/prefix/api/v2/"),
        )
        assertEquals(
            "https://danmu.example.com/api/v2/fongmi/danmaku?name=%E5%BA%86%E4%BD%99%E5%B9%B4&episode=%E7%AC%AC5%E9%9B%86",
            DanmuApi.fongmiUrl("https://danmu.example.com", "庆余年", "第5集"),
        )
        val json = """[
          {"name":"庆余年 - 第6集","url":"https://h/api/v2/comment/2?format=xml"},
          {"name":"庆余年 - 第5集","url":"https://h/api/v2/comment/1?format=xml"}
        ]"""
        val candidates = DanmuApi.parseCandidates(json, "庆余年", "第5集")
        assertEquals(2, candidates.size)
        assertTrue(candidates[0].name.contains("第5集"))
        assertEquals(
            listOf(123L to "庆余年"),
            DanmuApi.parseSearchAnime(
                """{"animes":[{"animeId":123,"animeTitle":"庆余年"}]}""",
            ),
        )
        assertEquals(
            listOf(456L to "第1集"),
            DanmuApi.parseBangumiEpisodes(
                """{"bangumi":{"episodes":[{"episodeId":456,"episodeTitle":"第1集"}]}}""",
            ),
        )
    }
}
