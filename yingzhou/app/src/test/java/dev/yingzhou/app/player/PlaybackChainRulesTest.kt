package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.PlaybackBehaviorRules
import dev.yingzhou.app.player.advanced.PlaybackOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackChainRulesTest {

    private val urls = listOf("a", "", "c", "", "e")

    @Test fun stepPlayableSkipsBlank() {
        assertEquals(2, PlaybackChainRules.stepPlayable(urls, 0, 1))
        assertEquals(4, PlaybackChainRules.stepPlayable(urls, 2, 1))
        assertNull(PlaybackChainRules.stepPlayable(urls, 4, 1))
        assertEquals(2, PlaybackChainRules.stepPlayable(urls, 4, -1))
        assertNull(PlaybackChainRules.stepPlayable(urls, 0, -1))
        assertNull(PlaybackChainRules.stepPlayable(emptyList(), 0, 1))
    }

    @Test fun nearestPlayablePrefersTargetThenForward() {
        assertEquals(2, PlaybackChainRules.nearestPlayable(urls, 2))
        assertEquals(2, PlaybackChainRules.nearestPlayable(urls, 1))
        assertEquals(4, PlaybackChainRules.nearestPlayable(urls, 3))
        assertEquals(0, PlaybackChainRules.nearestPlayable(listOf("a", "", ""), 2))
        assertNull(PlaybackChainRules.nearestPlayable(listOf("", ""), 0))
    }

    @Test fun resumeDecisionContinuing() {
        val d = PlaybackChainRules.resumeDecision(urls, 2, 754_000L, 2_700_000L)
        assertEquals(2, d.episodeIndex)
        assertTrue(d.continuing)
        assertEquals(754_000L, d.positionMs)
    }

    @Test fun resumeDecisionFinishedAdvances() {
        val d = PlaybackChainRules.resumeDecision(urls, 2, 2_695_000L, 2_700_000L)
        assertEquals(4, d.episodeIndex)
        assertTrue(d.finishedAdvance)
        assertFalse(d.continuing)
        // 最后一集看完回到本集重播
        val last = PlaybackChainRules.resumeDecision(urls, 4, 2_695_000L, 2_700_000L)
        assertEquals(4, last.episodeIndex)
        assertFalse(last.finishedAdvance)
    }

    @Test fun resumeDecisionNoHistoryOrBlankHistory() {
        assertEquals(0, PlaybackChainRules.resumeDecision(urls, null, 0L, 0L).episodeIndex)
        // 历史集地址已空：退回第一集可播集，不播空地址
        assertEquals(0, PlaybackChainRules.resumeDecision(urls, 1, 500_000L, 2_700_000L).episodeIndex)
        // 进度太浅不算继续播放
        val shallow = PlaybackChainRules.resumeDecision(urls, 2, 5_000L, 2_700_000L)
        assertEquals(2, shallow.episodeIndex)
        assertFalse(shallow.continuing)
        assertNull(PlaybackChainRules.resumeDecision(listOf("", ""), null, 0L, 0L).episodeIndex)
    }

    @Test fun clockFormatsHours() {
        assertEquals("00:00", PlaybackChainRules.clock(0L))
        assertEquals("12:34", PlaybackChainRules.clock(754_000L))
        assertEquals("2:05:30", PlaybackChainRules.clock(7_530_000L))
        assertEquals("00:00", PlaybackChainRules.clock(-5L))
    }

    @Test fun siteBadges() {
        assertEquals("网盘 · 需登录", PlaybackChainRules.siteBadge("CATVOD", true))
        assertEquals("CMS 直连", PlaybackChainRules.siteBadge("CMS_JSON", false))
        assertEquals("CMS 直连", PlaybackChainRules.siteBadge("CMS_XML", false))
        assertEquals("JS 源 · 不支持", PlaybackChainRules.siteBadge("JAVASCRIPT", false))
        assertEquals("", PlaybackChainRules.siteBadge("CATVOD", false))
        assertEquals("", PlaybackChainRules.siteBadge("REMOTE_PYTHON", false))
    }

    @Test fun resolveCandidateUrlRelative() {
        val base = "https://danmu.example.com/prefix"
        assertEquals("https://cdn.example.com/a.xml",
            PlaybackChainRules.resolveCandidateUrl(base, "https://cdn.example.com/a.xml"))
        assertEquals("https://danmu.example.com/api/v2/comment/1?format=xml",
            PlaybackChainRules.resolveCandidateUrl(base, "/api/v2/comment/1?format=xml"))
        assertEquals("https://danmu.example.com/prefix/api/v2/comment/1",
            PlaybackChainRules.resolveCandidateUrl(base, "api/v2/comment/1"))
        assertEquals("https://danmu.example.com/api/v2/comment/1",
            PlaybackChainRules.resolveCandidateUrl(base, "//danmu.example.com/api/v2/comment/1"))
        assertEquals("", PlaybackChainRules.resolveCandidateUrl(base, " "))
    }

    @Test fun nextPlayableIndexSkipsBlank() {
        assertEquals(2, PlaybackBehaviorRules.nextPlayableIndex(PlaybackOrder.SEQUENTIAL, 0, urls))
        assertNull(PlaybackBehaviorRules.nextPlayableIndex(PlaybackOrder.SEQUENTIAL, 4, urls))
        assertNull(PlaybackBehaviorRules.nextPlayableIndex(PlaybackOrder.PAUSE_AT_END, 0, urls))
        assertEquals(2, PlaybackBehaviorRules.nextPlayableIndex(PlaybackOrder.REPEAT_ONE, 2, urls))
    }
}
