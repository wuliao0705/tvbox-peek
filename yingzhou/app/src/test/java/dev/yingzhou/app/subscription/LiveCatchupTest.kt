package dev.yingzhou.app.subscription

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 直播回看：shift/xtream-codes 派生、能力口径、回看 Vod 构造。无 JDK 环境未实际执行。 */
class LiveCatchupTest {
    private val now = 1_700_000_000_000L
    private val start = now - 3_600_000L
    private val stop = now - 1_800_000L

    @Test fun shiftAppendsUtcLutc() {
        val spec = LiveCatchupResolver.parseSpec(mapOf(
            "catchup" to "shift", "catchup-days" to "3"))
        assertTrue(spec.capable)
        assertEquals(3, spec.effectiveDays)
        assertEquals("https://cdn.example/live.m3u8?utc=${start / 1000}&lutc=${now / 1000}",
            LiveCatchupResolver.resolve("https://cdn.example/live.m3u8", spec, start, stop, now).url)
        // 已有查询参数时用 & 续接
        assertTrue(LiveCatchupResolver.resolve("https://cdn.example/live.m3u8?token=1",
            spec, start, stop, now).url!!.contains("&utc="))
    }

    @Test fun xtreamCodesDerivesTimeshift() {
        val spec = LiveCatchupResolver.parseSpec(mapOf(
            "catchup" to "xtream-codes", "catchup-days" to "7"))
        val zone = java.util.TimeZone.getTimeZone("UTC")
        // 2023-11-14T21:13:20Z 开始、30 分钟节目（now=1700000000s）
        val url = LiveCatchupResolver.resolve(
            "http://panel.example:8080/live/user1/pass1/12345.ts",
            spec, start, stop, now, zone).url
        assertEquals(
            "http://panel.example:8080/timeshift/user1/pass1/30/2023-11-14:21-13/12345.ts", url)
        // 省 /live 前缀、无扩展名默认 .ts；时长向上取整分钟
        val bare = LiveCatchupResolver.resolve(
            "https://panel.example/user1/pass1/99",
            spec, start, stop + 30_000L, now, zone).url
        assertEquals(
            "https://panel.example/timeshift/user1/pass1/31/2023-11-14:21-13/99.ts", bare)
        // 形态对不上不猜：普通 m3u8 地址拒绝
        assertEquals(LiveCatchupResolver.Reject.BAD_TEMPLATE,
            LiveCatchupResolver.resolve("https://cdn.example/a/b/c/d.m3u8",
                spec, start, stop, now, zone).reject)
    }

    @Test fun capabilityAndEffectiveDays() {
        // 已知类型未声明天数：可回看、默认 7 天
        val shiftNoDays = LiveCatchupResolver.parseSpec(mapOf("catchup" to "shift"))
        assertTrue(shiftNoDays.capable)
        assertEquals(7, shiftNoDays.effectiveDays)
        // 未知类型无模板：即使声明天数也生成不了，不算支持（UI 明示口径）
        val unknown = LiveCatchupResolver.parseSpec(mapOf(
            "catchup" to "vod", "catchup-days" to "7"))
        assertFalse(unknown.capable)
        assertEquals(0, unknown.effectiveDays)
        assertEquals(LiveCatchupResolver.Reject.NO_CATCHUP,
            LiveCatchupResolver.resolve("https://x/live", unknown, start, stop, now).reject)
        // 未知类型有模板：模板说了算
        val templated = LiveCatchupResolver.parseSpec(mapOf(
            "catchup" to "vod", "catchup-source" to "https://x/{utc}/{lutc}.m3u8"))
        assertTrue(templated.capable)
        assertEquals("https://x/${start / 1000}/${now / 1000}.m3u8",
            LiveCatchupResolver.resolve("https://x/live", templated, start, stop, now).url)
        // timeshift 天数写法与 catchup 纯数字写法
        assertEquals(5, LiveCatchupResolver.parseSpec(mapOf("timeshift" to "5")).effectiveDays)
        val numeric = LiveCatchupResolver.parseSpec(mapOf("catchup" to "4"))
        assertTrue(numeric.capable)
        assertEquals(4, numeric.effectiveDays)
        // flussonic 变体走 append 约定
        assertTrue(LiveCatchupResolver.parseSpec(mapOf(
            "catchup" to "flussonic-hls", "catchup-days" to "2")).capable)
    }

    @Test fun playlistCatchupVodCarriesHeaders() = runBlocking {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="cctv1" group-title="央视" catchup="shift" catchup-days="3",CCTV1
            #EXTVLCOPT:http-user-agent=Mozilla/5.0 (TV)
            #EXTVLCOPT:http-referrer=https://ref.example.com/a&b
            https://example.com/cctv1.m3u8
            #EXTINF:-1 group-title="卫视",湖南卫视
            https://example.com/hunan.m3u8
        """.trimIndent()
        val playlist = LivePlaylist.parse("https://example.com/live.m3u", m3u)
        assertTrue(playlist.hasCatchup("https://example.com/cctv1.m3u8"))
        assertEquals(3, playlist.catchupDays("https://example.com/cctv1.m3u8"))
        assertFalse(playlist.hasCatchup("https://example.com/hunan.m3u8"))
        assertEquals(0, playlist.catchupDays("https://example.com/hunan.m3u8"))

        val vod = playlist.catchupVod("https://example.com/cctv1.m3u8",
            "新闻联播", start, stop, now)!!
        // vodId 是回看地址本身（与直播 id 区分，防播放器恢复成直播）
        assertEquals("https://example.com/cctv1.m3u8?utc=${start / 1000}&lutc=${now / 1000}",
            vod.vodId)
        assertEquals("CCTV1 · 新闻联播", vod.vodName)
        assertEquals("直播回看", vod.vodPlayFrom)
        // 选集地址带管道头，值里的空格/& 已编码，splitPipeHeaders 可还原
        val token = vod.vodPlayUrl.substringAfter('$')
        assertTrue(token.startsWith(vod.vodId + "|"))
        assertTrue(token.contains("User-Agent=Mozilla/5.0%20(TV)"))
        assertTrue(token.contains("Referer=https://ref.example.com/a%26b"))
        // 不支持回看的频道与超窗节目都返回 null
        assertNull(playlist.catchupVod("https://example.com/hunan.m3u8",
            "节目", start, stop, now))
        assertNull(playlist.catchupVod("https://example.com/cctv1.m3u8",
            "旧节目", now - 4L * 86_400_000, now - 4L * 86_400_000 + 60_000, now))
    }

    @Test fun underscoreCatchupAttrsParsed() = runBlocking {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 catchup="default" catchup_days="2" catchup_source="https://cdn.example/ts/{utc}-{duration}.m3u8",回看台
            https://example.com/a.m3u8
        """.trimIndent()
        val playlist = LivePlaylist.parse("https://example.com/live.m3u", m3u)
        assertEquals(2, playlist.catchupDays("https://example.com/a.m3u8"))
        assertEquals("https://cdn.example/ts/${start / 1000}-1800.m3u8",
            playlist.catchupUrl("https://example.com/a.m3u8", start, stop, now))
    }
}
