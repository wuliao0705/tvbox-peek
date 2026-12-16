package dev.yingzhou.app.player

import dev.yingzhou.app.wechat.WxMediaExtract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261216Test {

    @Test fun srtParseAndCueAt() {
        val cues = SubtitleCues.parse(
            """
            1
            00:00:01,000 --> 00:00:03,500
            你好<i>世界</i>

            2
            00:00:04.000 --> 00:00:06.000
            第二行
            续行

            bad block
            """.trimIndent()
        )
        assertEquals(2, cues.size)
        assertEquals("你好世界", cues[0].text)
        assertEquals("第二行\n续行", cues[1].text)
        assertEquals("你好世界", SubtitleCues.cueAt(cues, 2_000)?.text)
        assertNull(SubtitleCues.cueAt(cues, 3_600))
        // 偏移 +1s：字幕延后，2s 处还看不到第一条
        assertNull(SubtitleCues.cueAt(cues, 1_500, offsetMs = 1_000))
    }

    @Test fun vttAndAssAndLrc() {
        val vtt = SubtitleCues.parse(
            "WEBVTT\n\nNOTE comment\n\n00:01.000 --> 00:02.500 align:start\nVTT行\n"
        )
        assertEquals(1, vtt.size)
        assertEquals(1_000L, vtt[0].startMs)

        val ass = SubtitleCues.parse(
            """
            [Events]
            Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
            Dialogue: 0,0:00:01.00,0:00:03.50,Default,,0,0,0,,{\pos(1,2)}第一行\N第二行,带逗号
            """.trimIndent()
        )
        assertEquals(1, ass.size)
        assertEquals("第一行\n第二行,带逗号", ass[0].text)
        assertEquals(3_500L, ass[0].endMs)

        val lrc = SubtitleCues.parse("[offset:+500]\n[00:01.00][00:10.00]副歌\n[00:05.00]主歌\n")
        assertEquals(3, lrc.size)
        assertEquals(1_500L, lrc[0].startMs)
        assertEquals("主歌", lrc[1].text)
        assertEquals(15_500L, lrc[2].endMs)
    }

    @Test fun skipSegmentMarkAndReuse() {
        val intro = SkipSegmentRules.markIntro(90_000)!!
        assertNull(SkipSegmentRules.markIntro(1_000))
        assertNull(SkipSegmentRules.markIntro(20 * 60_000L))
        val outro = SkipSegmentRules.markOutro(1_320_000, 1_380_000)!!
        val cfg = SeriesSkipConfig("s1", intro, outro)
        assertEquals(90_000L, SkipSegmentRules.skipTarget(cfg, 5_000))
        assertNull(SkipSegmentRules.skipTarget(cfg, 100_000))
        assertEquals(1_380_000L, SkipSegmentRules.skipTarget(cfg, 1_330_000))
        assertNull(SkipSegmentRules.skipTarget(cfg.copy(autoSkip = false), 5_000))
        val round = SkipSegmentRules.decode("s1", SkipSegmentRules.encode(cfg))
        assertEquals(cfg.intro, round.intro)
        assertEquals(cfg.outro, round.outro)
        assertTrue(SkipSegmentRules.decode("s1", "garbage").segments().isEmpty())
    }

    @Test fun kernelPolicy() {
        val cands = listOf(
            KernelCandidate("exo", priority = 10),
            KernelCandidate("ijk", priority = 5),
            KernelCandidate("vlc", supportsLive = false, priority = 8),
        )
        assertEquals(KernelDecision.Play("exo", 30_000), PlaybackKernelPolicy.choose(cands, false, 30_000))
        // 直播不套点播进度、且跳过不支持直播的 vlc 换核顺序
        val d = PlaybackKernelPolicy.onFailure(
            cands, listOf("exo"), KernelFailure.DECODE_ERROR, isLive = true, positionMs = 60_000,
        )
        assertEquals(KernelDecision.Play("ijk", 0), d)
        // 鉴权/付费直接停，不换核
        assertTrue(
            PlaybackKernelPolicy.onFailure(cands, listOf("exo"), KernelFailure.AUTH_OR_PAID, false, 0)
                is KernelDecision.Stop
        )
        // 网络超时同核退避重试
        val r = PlaybackKernelPolicy.onFailure(
            cands, listOf("exo"), KernelFailure.NETWORK_TIMEOUT, false, 12_000, sameKernelRetries = 1,
        )
        assertEquals(KernelDecision.RetrySame("exo", 2_000, 12_000), r)
        assertEquals(KernelFailure.AUTH_OR_PAID, PlaybackKernelPolicy.classifyHttp(403))
        assertEquals(KernelFailure.NOT_FOUND, PlaybackKernelPolicy.classifyHttp(404))
    }

    @Test fun wxMediaExtract() {
        val html = """
            <img data-src="https://mmbiz.qpic.cn/mmbiz_jpg/aaa/640?wx_fmt=jpeg" src="https://mmbiz.qpic.cn/placeholder">
            <img data-src="https://mmbiz.qpic.cn/mmbiz_jpg/aaa/640?wx_fmt=jpeg">
            <img src="https://example.com/other.jpg">
            <audio src="https://mpvoice.qpic.cn/voice.mp3?x=1"></audio>
            <a href="https://mp.weixin.qq.com/mp/appmsgalbum?__biz=abc&amp;album_id=123">合集</a>
            <script>var album_name = "我的合集";</script>
        """.trimIndent()
        val media = WxMediaExtract.extract(html)
        assertEquals(1, media.images.size)
        assertEquals(1, media.audios.size)
        assertEquals("我的合集", media.albumName)
        assertTrue(media.albumUrl.contains("appmsgalbum"))
        assertTrue(WxMediaExtract.extract("<p>无媒体</p>").audios.isEmpty())
    }
}
