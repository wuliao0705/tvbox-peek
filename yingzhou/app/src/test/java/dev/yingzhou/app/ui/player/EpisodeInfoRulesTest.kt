package dev.yingzhou.app.ui.player

import dev.yingzhou.app.recommendation.TmdbEpisodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeInfoRulesTest {
    @Test fun parsesChineseEpisodeTitle() {
        val c = EpisodeInfoRules.card("第3集 风起", 2)
        assertEquals("E03", c.label); assertEquals("风起", c.title)
    }
    @Test fun parsesDateEpisode() {
        val c = EpisodeInfoRules.card("20261218期 嘉宾特辑", 0)
        assertEquals("2026-12-18", c.label); assertEquals("嘉宾特辑", c.title)
    }
    @Test fun tmdbRichInfoWins() {
        val c = EpisodeInfoRules.card("第1集", 0,
            tmdb = TmdbEpisodeInfo(1, "序章", "still.jpg", "介绍", "2026-01-01", 42))
        assertTrue(c.hasRichInfo); assertEquals("42 分钟", c.runtimeLabel)
        assertEquals("still.jpg", c.stillUrl)
    }
    @Test fun missingInfoFallsBackNotBlank() {
        val c = EpisodeInfoRules.card("", 4, vodOverview = "影片简介")
        assertEquals("E05", c.label); assertEquals("影片简介", c.overview)
    }
    @Test fun stageStepsMonotonic() {
        val steps = PlaybackLoadStage.entries.map { EpisodeInfoRules.stageStep(it).second }
        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a - .25f })
        assertEquals(3, EpisodeInfoRules.stageStep(null).first)
    }
}
