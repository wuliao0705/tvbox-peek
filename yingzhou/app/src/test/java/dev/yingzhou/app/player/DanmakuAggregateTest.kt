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

    @Test fun titleVariantsForSeasonedShortDrama() {
        // 短剧带季后缀：原题、剧名+第N季、剧名本体三查。
        assertEquals(
            listOf("万妖图录传第十六季", "万妖图录传 第16季", "万妖图录传"),
            DanmakuMatcher.titleVariants("万妖图录传第十六季"))
        assertEquals(listOf("庆余年"), DanmakuMatcher.titleVariants("庆余年"))
    }

    @Test fun prefsDensityAndOffset() {
        val comments = (0 until 10).map { DanmakuComment(it * 1000L, "c$it") }
        val thinned = DanmakuPrefs(density = 0.5f).apply(comments)
        assertEquals(5, thinned.size)
        // 起点 2 秒宽容：偏移后 [-2s,0) 钳到 0 不丢，整表保留。
        val shifted = DanmakuPrefs(offsetSec = -2).apply(comments)
        assertEquals(10, shifted.size)
        assertEquals(0L, shifted[0].timeMs)
        assertEquals(0L, shifted[2].timeMs)
        assertEquals(1_000L, shifted[3].timeMs)
        // 偏移把整表滤空时退回未偏移完整结果，防误判加载失败。
        val fallback = DanmakuPrefs(offsetSec = -120).apply(comments)
        assertEquals(10, fallback.size)
        assertEquals(0L, fallback[0].timeMs)
        // 用户屏蔽规则滤空则尊重规则，不退回。
        val blocked = DanmakuPrefs(
            filter = DanmakuFilterRules.Rules(blockedKeywords = listOf("c")),
        ).apply(comments)
        assertTrue(blocked.isEmpty())
        assertTrue(DanmakuPrefs(enabled = false).apply(comments).isEmpty())
    }

    @Test fun danmuApiUrlsAndCandidates() {
        assertEquals(
            "https://danmu.example.com/prefix",
            DanmuApi.normalizeBase("danmu.example.com/prefix/api/v2/"),
        )
        assertEquals("http://localhost:9321",
            DanmuApi.normalizeBase("http://localhost:9321/"))
        assertEquals("http://127.0.0.1:9321",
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

    @Test fun nonMainEpisodesExcludedFromMainMatch() {
        assertTrue(DanmakuMatcher.isNonMainEpisode("第5集预告"))
        assertTrue(DanmakuMatcher.isNonMainEpisode("抢先看：第6集"))
        assertTrue(DanmakuMatcher.isNonMainEpisode("幕后花絮"))
        assertTrue(DanmakuMatcher.isNonMainEpisode("前情提要"))
        assertTrue(!DanmakuMatcher.isNonMainEpisode("第5集"))
        // 同集号预告不许顶替正片。
        assertTrue(DanmakuMatcher.score("庆余年", "第5集", "庆余年 - 第5集预告") < 0)
        val json = """[
          {"name":"庆余年 - 第5集预告","url":"https://h/api/v2/comment/9?format=xml"},
          {"name":"庆余年 - 第5集","url":"https://h/api/v2/comment/1?format=xml"}
        ]"""
        val candidates = DanmuApi.parseCandidates(json, "庆余年", "第5集")
        assertEquals(1, candidates.size)
        assertTrue(candidates[0].url.contains("/1?"))
        // 用户看的本身是预告时不排除同类。
        assertEquals(2, DanmuApi.parseCandidates(json, "庆余年", "第5集预告").size)
    }

    @Test fun pickEpisodeOnlyFromMainGroup() {
        val eps = listOf(
            90L to "先导预告", 91L to "第1集", 92L to "第2集花絮",
            93L to "第2集", 94L to "第3集",
        )
        assertEquals(93L, DanmakuMatcher.pickEpisode(eps, "第2集")?.first)
        // 无集号标题按正片组序号兜底，组首预告不令序号错位。
        val unnumbered = listOf(90L to "预告片", 91L to "正片一", 92L to "正片二")
        assertEquals(92L, DanmakuMatcher.pickEpisode(unnumbered, "第2集")?.first)
        // 正片组为空宁缺毋挂预告弹幕。
        assertEquals(null, DanmakuMatcher.pickEpisode(listOf(90L to "预告"), "第1集"))
    }
}
