package dev.yingzhou.app.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SniffCandidateRulesTest {

    @Test fun strongExtensions() {
        assertTrue(SniffCandidateRules.isStrong("https://cdn.example.com/v/index.m3u8?token=1"))
        assertTrue(SniffCandidateRules.isStrong("https://cdn.example.com/v/movie.mp4"))
        assertTrue(SniffCandidateRules.isStrong("https://cdn.example.com/v/manifest.mpd"))
    }

    @Test fun disguisedHlsIsWeakCandidate() {
        // 咕噜类 m.php?data= 伪装清单：此前嗅探漏掉白等 20 秒。
        val url = "https://api.example.com/m.php?data=abc123"
        assertTrue(SniffCandidateRules.isCandidate(url))
        assertFalse(SniffCandidateRules.isStrong(url))
        assertEquals("m3u8", SniffCandidateRules.inferFormat(url))
        assertTrue(SniffCandidateRules.isCandidate("https://cdn.example.com/hls/live/stream"))
        assertTrue(SniffCandidateRules.isCandidate("https://cdn.example.com/play?type=m3u8&id=1"))
    }

    @Test fun segmentsAndJunkRejected() {
        assertFalse(SniffCandidateRules.isCandidate("https://cdn.example.com/v/seg001.ts"))
        assertFalse(SniffCandidateRules.isCandidate("https://cdn.example.com/v/init.m4s"))
        assertFalse(SniffCandidateRules.isCandidate("https://ads.example.com/ads/pre.mp4"))
        assertFalse(SniffCandidateRules.isCandidate("https://cdn.example.com/cover.jpg"))
        assertFalse(SniffCandidateRules.isCandidate("https://cdn.example.com/app.js"))
        assertFalse(SniffCandidateRules.isCandidate("blob:https://example.com/123"))
    }

    @Test fun acceptHeaderEvidence() {
        assertTrue(SniffCandidateRules.isStrong(
            "https://cdn.example.com/stream/abc", "application/vnd.apple.mpegurl"))
        assertTrue(SniffCandidateRules.isCandidate(
            "https://cdn.example.com/stream/abc", "video/mp4"))
        assertEquals("mpd", SniffCandidateRules.inferFormat(
            "https://cdn.example.com/stream/abc", "application/dash+xml"))
    }

    @Test fun payloadCodecSharesSniffRules() {
        assertTrue(PushPayloadCodec.isMedia("https://api.example.com/m.php?data=abc"))
        assertFalse(PushPayloadCodec.isMedia("https://cdn.example.com/v/seg001.ts"))
        assertTrue(PushPayloadCodec.isMedia("content://media/external/video/1"))
    }

    @Test fun decodeParseForms() {
        // parse 布尔/字符串、url 数组：此前判 parse=0 直播网页或无 url。
        assertEquals(1, PushPayloadCodec.decode(
            """{"url":"https://v.example.com/play/1","parse":true}""").parse)
        assertEquals(1, PushPayloadCodec.decode(
            """{"url":"https://v.example.com/play/1","parse":"1"}""").parse)
        assertEquals(0, PushPayloadCodec.decode(
            """{"url":"https://cdn.example.com/a.m3u8","parse":0}""").parse)
        assertEquals("https://cdn.example.com/a.m3u8", PushPayloadCodec.decode(
            """{"url":["https://cdn.example.com/a.m3u8","https://cdn.example.com/b.m3u8"]}""").url)
    }
}
