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
        // 优化58 路3：总时长随决策带出，集卡续播条有真实分母。
        assertEquals(2_700_000L, d.durationMs)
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
        assertEquals("drpy JS 源", PlaybackChainRules.siteBadge("JAVASCRIPT", false))
        assertEquals("", PlaybackChainRules.siteBadge("CATVOD", false))
        assertEquals("", PlaybackChainRules.siteBadge("REMOTE_PYTHON", false))
    }

    @Test fun resolveCandidateUrlRelative() {
        val base = "https://danmu.example.com/prefix"
        assertEquals("https://cdn.example.com/a.xml",
            PlaybackChainRules.resolveCandidateUrl(base, "https://cdn.example.com/a.xml"))
        assertEquals("https://danmu.example.com/prefix/api/v2/comment/1?format=xml",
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

    @Test fun bestGroupPrefersDirectOverPanAndParse() {
        val groups = listOf(
            "夸克" to listOf("https://pan.quark.cn/s/abc"),
            "解析线" to listOf("https://site.example/share/1.html"),
            "高清" to listOf("https://cdn.example.com/a/index.m3u8"),
        )
        assertEquals(2, PlaybackChainRules.bestGroupIndex(groups, 0))
        // 目标集在直链线没地址时退到有地址的线路
        val sparse = listOf(
            "夸克" to listOf("https://pan.quark.cn/s/a", "https://pan.quark.cn/s/b"),
            "高清" to listOf("https://cdn.example.com/a.m3u8", ""),
        )
        assertEquals(0, PlaybackChainRules.bestGroupIndex(sparse, 1))
        assertEquals(-1, PlaybackChainRules.bestGroupIndex(listOf("x" to listOf("")), 0))
    }

    @Test fun pipeHeadersSplitAndNormalize() {
        val (url, headers) = PlaybackChainRules.splitPipeHeaders(
            "https://cdn.example.com/a.m3u8|Referer=https%3A%2F%2Fsite.example%2F&User-Agent=UA1")
        assertEquals("https://cdn.example.com/a.m3u8", url)
        assertEquals("https://site.example/", headers["Referer"])
        assertEquals("UA1", headers["User-Agent"])
        val normalized = PlaybackChainRules.normalizeHeaders(
            "https://cdn.example.com/a.m3u8", mapOf("referer" to "https://x/", "Referer" to "https://y/", "Host" to "bad"))
        assertEquals("https://y/", normalized["Referer"])
        assertFalse(normalized.keys.any { it.equals("host", true) })
        // 无 Referer 补同源
        assertEquals("https://cdn.example.com/",
            PlaybackChainRules.normalizeHeaders("https://cdn.example.com/a.m3u8", emptyMap())["Referer"])
    }

    @Test fun directAndWebPageAndFormatInference() {
        assertTrue(PlaybackChainRules.isDirectMediaUrl("https://c.example.com/v.mp4?sign=1"))
        assertFalse(PlaybackChainRules.isDirectMediaUrl("https://c.example.com/share/abc"))
        assertTrue(PlaybackChainRules.looksLikeWebPage("https://c.example.com/share/abc"))
        assertTrue(PlaybackChainRules.looksLikeWebPage("https://c.example.com/play/1.html"))
        assertFalse(PlaybackChainRules.looksLikeWebPage("https://c.example.com/hls/abc"))
        assertEquals("m3u8", PlaybackChainRules.inferFormat("https://c.example.com/hls/abc"))
        assertEquals("m3u8", PlaybackChainRules.inferFormat("https://c.example.com/play?type=m3u8"))
        assertEquals("mp4", PlaybackChainRules.inferFormat("https://c.example.com/v.mp4", ""))
    }

    @Test fun guluPhpHlsEndpointIsDirectHls() {
        // 咕噜新咕噜4K：m.php?data= 返回 HLS（Content-Type image/png），
        // 此前被当网页送解析 + 中继后缀 /media，Exo 报容器不支持；PeekPro 直播可播。
        val u = "https://xfyvideo.online/m.php?data=abc123"
        assertTrue(PlaybackChainRules.isDirectMediaUrl(u))
        assertFalse(PlaybackChainRules.looksLikeWebPage(u))
        assertEquals("m3u8", PlaybackChainRules.inferFormat(u))
        // picovr 带 Referer 403：宿主剥掉且不补同源
        val h = PlaybackChainRules.normalizeHeaders(
            "https://v6-forum.picovr.com/v.mp4", mapOf("Referer" to "http://103.45.132.22:19987/"))
        assertFalse(h.keys.any { it.equals("referer", true) })
    }

    @Test fun humanErrorReasons() {
        assertTrue(PlaybackErrorText.humanReason("ERROR_CODE_IO_BAD_HTTP_STATUS", 403).contains("防盗链"))
        assertTrue(PlaybackErrorText.humanReason("ERROR_CODE_IO_BAD_HTTP_STATUS", 404).contains("失效"))
        assertTrue(PlaybackErrorText.humanReason("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT").contains("超时"))
        assertTrue(PlaybackErrorText.humanReason("ERROR_CODE_PARSING_CONTAINER_MALFORMED").contains("解析页"))
    }

    @Test fun dataManifestIsDirectMediaWithFormat() {
        // HTML 专区自拼清单（bilibili 852P 的 data MPD）：直链 + 格式靠 mime，
        // 不送解析/嗅探，Exo 不再判容器不支持。
        val mpd = "data:application/dash+xml;base64,PD94bWwgdmVyc2lvbj0iMS4wIj8+"
        assertTrue(PlaybackChainRules.isDirectMediaUrl(mpd))
        assertEquals("application/dash+xml", PlaybackChainRules.inferFormat(mpd))
        assertFalse(PlaybackChainRules.looksLikeWebPage(mpd))
        val hls = "data:application/vnd.apple.mpegurl;base64,I0VYVE0zR04="
        assertTrue(PlaybackChainRules.isDirectMediaUrl(hls))
        assertEquals("application/x-mpegurl", PlaybackChainRules.inferFormat(hls))
        assertFalse(PlaybackChainRules.isDirectMediaUrl("data:text/html;base64,PGI+"))
    }

    @Test fun xzhanApiM3u8Endpoint() {
        val u = "https://api-user.example.com/api/media/m3u8?path=hr-ai%2Ftwitter%2Fhls%2Fabc%2Findex.m3u8"
        assertEquals("m3u8", PlaybackChainRules.inferFormat(u))
        assertTrue(PlaybackChainRules.isDirectMediaUrl(u))
        assertFalse(PlaybackChainRules.looksLikeWebPage(u))
        assertEquals(0, PlaybackChainRules.lineRank("视频", u))
    }
}
