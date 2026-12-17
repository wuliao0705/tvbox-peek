package dev.yingzhou.app.player

import dev.yingzhou.app.data.PlayUrlParser
import dev.yingzhou.app.push.ParseServiceRules
import dev.yingzhou.app.push.PushPayloadCodec
import dev.yingzhou.app.push.SniffCandidateRules
import dev.yingzhou.app.subscription.PlayerResultRules
import dev.yingzhou.app.subscription.SubscriptionCodec
import dev.yingzhou.app.subscription.TvBoxJson
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** B组深化细节单测（接口/py/播放）：已写未跑，本机无JDK须CI。 */
class DeepDetailBTest {
    @Test fun directMediaHostAndPathOnly() {
        assertFalse(PlaybackChainRules.isDirectMediaUrl("https://x.example.com/share?u=127.0.0.1"))
        assertTrue(PlaybackChainRules.isDirectMediaUrl("http://127.0.0.1:8080/index.m3u8"))
        assertFalse(PlaybackChainRules.isDirectMediaUrl("https://x.example.com/page?file=a.mp4"))
        assertFalse(PlaybackChainRules.isDirectMediaUrl("https://cdn.example.com/seg001.ts"))
        assertFalse(PlaybackChainRules.isPhpHlsEndpoint("https://x.example.com/m.php?data="))
        assertTrue(PlaybackChainRules.isPhpHlsEndpoint("https://x.example.com/m.php?data=abc"))
    }
    @Test fun lineRankWordBoundaries() {
        assertTrue(PlaybackChainRules.lineRank("1150p直链", "https://cdn.example.com/a.m3u8") < 10)
        assertTrue(PlaybackChainRules.lineRank("Japan线", "https://cdn.example.com/a.m3u8") < 10)
        assertEquals(60, PlaybackChainRules.lineRank("115网盘", "https://x.example.com/share/1"))
        assertEquals(70, PlaybackChainRules.lineRank("磁力", "magnet:?xt=urn:btih:abc"))
        assertEquals(55, PlaybackChainRules.lineRank("分片", "https://cdn.example.com/s.ts"))
    }
    @Test fun pipeHeadersPreservePlusAndHopByHopDropped() {
        val (url, h) = PlaybackChainRules.splitPipeHeaders(
            "https://cdn.example.com/a.m3u8|User-Agent=Mozilla%2F5.0+C%2B%2B&Referer=https://x.example.com/")
        assertEquals("https://cdn.example.com/a.m3u8", url)
        assertEquals("Mozilla/5.0+C++", h["User-Agent"])
        val n = PlaybackChainRules.normalizeHeaders("https://cdn.example.com/a.m3u8",
            mapOf("Range" to "bytes=0-", "Content-Length" to "9", "Referer" to ""))
        assertFalse(n.containsKey("Range")); assertFalse(n.containsKey("Referer"))
    }
    @Test fun inferFormatAliasesAndQueryPrecision() {
        assertEquals("m3u8", PlaybackChainRules.inferFormat("https://x.example.com/play", "hls"))
        assertEquals("", PlaybackChainRules.inferFormat("https://x.example.com/play?next=a.mp4", "video"))
        assertEquals("mpd", PlaybackChainRules.inferFormat("https://x.example.com/a.mpd?x=.mp4"))
    }
    @Test fun resumeNegativePosition() {
        val d = PlaybackChainRules.resumeDecision(listOf("a", "b"), 0, -5000, 60000)
        assertEquals(0, d.episodeIndex); assertFalse(d.continuing)
    }
    @Test fun parseFlagSingleCharAndTargetUrl() {
        val svc = ParseServiceRules.Service("q解析", "https://jx.example.com/a", 1, listOf("q"))
        assertFalse(ParseServiceRules.flagMatches(svc, "qq"))
        assertEquals("https://jx.example.com/a?url=ENC",
            ParseServiceRules.targetUrl("https://jx.example.com/a", "x") { "ENC" })
        val (json, _) = ParseServiceRules.ordered(listOf(
            ParseServiceRules.Service("a", "https://jx.example.com/?url=", 1),
            ParseServiceRules.Service("b", "https://jx.example.com/?url=", 1),
            ParseServiceRules.Service("c", "", 1)), "qq")
        assertEquals(1, json.size)
    }
    @Test fun sniffQueryJunkNotKilled() {
        assertTrue(SniffCandidateRules.isStrong("https://cdn.example.com/v/a.m3u8?from=/ads/"))
        assertFalse(SniffCandidateRules.isCandidate("https://cdn.example.com/page?file=a.mp4"))
    }
    @Test fun diagnosis401NotSourceBadAndEvidenceLevel() {
        val d = LineFailureDiagnosis.classify("", 401)
        assertFalse(d.sourceBad)
        assertTrue("E1" in LineFailureDiagnosis.evidenceLevel(
            LineFailureDiagnosis.classify("", 403)))
        assertEquals(LineFailureDiagnosis.Kind.FORBIDDEN,
            LineFailureDiagnosis.classify("HTTP/1.1 403 Forbidden").kind)
    }
    @Test fun playerResultForms() {
        val o = JSONObject("""{"playUrl":["https://cdn.example.com/a.m3u8"],"parse":"true",
            "headers":{"Referer":"https://x.example.com/"},"subtitle":["https://x.example.com/a.vtt"],
            "format":"hls"}""")
        assertEquals("https://cdn.example.com/a.m3u8", PlayerResultRules.playUrl(o))
        assertEquals(1, PlayerResultRules.parseFlag(o))
        assertEquals("https://x.example.com/", PlayerResultRules.headers(o)["Referer"])
        assertEquals("https://x.example.com/a.vtt", PlayerResultRules.subtitle(o))
        val p = TvBoxJson.player(o)
        assertEquals(1, p.parse); assertTrue(p.url.endsWith("a.m3u8"))
    }
    @Test fun pushPayloadSubtitleAndFile() {
        val p = PushPayloadCodec.decode(
            """{"url":"https://cdn.example.com/a.mp4","subtitle":"https://x.example.com/a.srt"}""")
        assertEquals("https://x.example.com/a.srt", p.subtitle)
        assertEquals("file:///sdcard/a.mp4", PushPayloadCodec.decode("file:///sdcard/a.mp4").url)
    }
    @Test fun playUrlAmpAndCodecHtml() {
        val g = PlayUrlParser.parse("线A", "第1集\$https://cdn.example.com/a.m3u8?x=1&amp;y=2")
        assertEquals("https://cdn.example.com/a.m3u8?x=1&y=2", g[0].episodes[0].url)
        assertFalse(SubscriptionCodec.looksLikeConfig("<html><body>验证</body></html>"))
        assertTrue(SubscriptionCodec.looksLikeConfig("""{"sites":[]}"""))
    }
    @Test fun tvBoxPageCountDerivedAndBlankRowsDropped() {
        val page = TvBoxJson.page(JSONObject(
            """{"list":[{"vod_id":"1","vod_name":"a"},{}],"total":95,"limit":20}"""), 1)
        assertEquals(5, page.pageCount); assertEquals(1, page.list.size)
    }
    @Test fun m3u8AdFilterMajorityGuard() {
        // 广告段占多数时主域名/中位数被广告污染，判定为空、整表保留不误删正片
        val segs = (1..8).map { M3u8AdFilter.Segment(2.0, "https://ad.example.com/ad/$it.ts", false) } +
            (1..4).map { M3u8AdFilter.Segment(10.0, "https://cdn.example.com/$it.ts", false) }
        assertTrue(M3u8AdFilter.adSegmentIndices(segs).isEmpty())
        val playlist = "#EXTM3U\n" + segs.joinToString("\n") { "#EXTINF:${it.duration},\n${it.uri}" } + "\n#EXT-X-ENDLIST\n"
        assertEquals(playlist, M3u8AdFilter.filter(playlist))
    }
    @Test fun kernelAndLiveGuards() {
        assertEquals(PlaybackKernelPolicy.MAX_ATTEMPTS, 4)
        assertTrue(PlaybackKernelPolicy.classifyHttp(429) == KernelFailure.NETWORK_TIMEOUT)
        val lines = listOf(LiveFailoverPolicy.Line("a", 1, 999999),
            LiveFailoverPolicy.Line("b", 0, 0))
        assertEquals("b", LiveFailoverPolicy.next("a", lines, 1000,
            LiveFailoverPolicy.ErrorKind.NETWORK)?.id)
    }
}
