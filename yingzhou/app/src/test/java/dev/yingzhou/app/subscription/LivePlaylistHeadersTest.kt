package dev.yingzhou.app.subscription

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 直播频道 header（EXTVLCOPT/EXTHTTP/管道参数）与 logo/group 单测。无 JDK 环境未实际执行。 */
class LivePlaylistHeadersTest {
    private val m3u = """
        #EXTM3U
        #EXTINF:-1 tvg-logo="https://example.com/cctv1.png" group-title="央视",CCTV1
        #EXTVLCOPT:http-user-agent=Mozilla/5.0 (TV)
        #EXTVLCOPT:http-referrer=https://example.com/
        https://example.com/cctv1.m3u8
        #EXTINF:-1 group-title="卫视",湖南卫视
        https://example.com/hunan.m3u8|User-Agent=PipeUA/1.0|Referer=https://ref.example.com/
        #EXTINF:-1,无头频道
        https://example.com/plain.m3u8
    """.trimIndent()

    @Test fun vlcOptHeadersReachPlayer() = runBlocking {
        val playlist = LivePlaylist.parse("https://example.com/live.m3u", m3u)
        val player = playlist.player("https://example.com/cctv1.m3u8", mapOf("X-Site" to "1"))!!
        assertEquals("Mozilla/5.0 (TV)", player.header["User-Agent"])
        assertEquals("https://example.com/", player.header["Referer"])
        assertEquals("1", player.header["X-Site"])
    }

    @Test fun pipeHeadersReachPlayerAndUrlStripped() = runBlocking {
        val playlist = LivePlaylist.parse("https://example.com/live.m3u", m3u)
        val player = playlist.player("https://example.com/hunan.m3u8", emptyMap())!!
        assertEquals("https://example.com/hunan.m3u8", player.url)
        assertEquals("PipeUA/1.0", player.header["User-Agent"])
        assertEquals("https://ref.example.com/", player.header["Referer"])
    }

    @Test fun logoGroupAndRemarksKept() = runBlocking {
        val playlist = LivePlaylist.parse("https://example.com/live.m3u", m3u)
        val vod = playlist.detail("https://example.com/cctv1.m3u8")!!
        assertEquals("https://example.com/cctv1.png", vod.vodPic)
        assertEquals("央视", vod.typeName)
        assertTrue(vod.vodRemarks.contains("User-Agent=Mozilla/5.0 (TV)"))
        val plain = playlist.detail("https://example.com/plain.m3u8")!!
        assertEquals("", plain.vodRemarks)
    }

    @Test fun livesChannelsKeepLogoGroupHeaders() {
        val config = SubscriptionParser.parse("https://example.com/cfg.json", """
            {"lives":[{"name":"直播","channels":[
              {"name":"CCTV1","group":"央视","logo":"https://example.com/logo.png",
               "ua":"ChanUA/2.0","referer":"https://r.example.com/",
               "urls":["https://example.com/cctv1.m3u8"]}
            ]}]}
        """.trimIndent())
        val playlistText = config.sites[0].raw.optString("yzPlaylistText")
        assertTrue(playlistText.contains("""group-title="央视""""))
        assertTrue(playlistText.contains("""tvg-logo="https://example.com/logo.png""""))
        assertTrue(playlistText.contains("#EXTVLCOPT:http-user-agent=ChanUA/2.0"))
        assertTrue(playlistText.contains("#EXTVLCOPT:http-referrer=https://r.example.com/"))
    }

    @Test fun tvgIdAndEpgUrlParsed() = runBlocking {
        val text = "#EXTM3U x-tvg-url=\"https://example.com/epg.xml.gz\"\n" +
            "#EXTINF:-1 tvg-id=\"cctv1\" group-title=\"央视\",CCTV1\nhttps://example.com/cctv1.m3u8\n"
        val playlist = LivePlaylist.parse("https://example.com/live.m3u", text)
        assertEquals("https://example.com/epg.xml.gz", playlist.epgUrl)
        assertEquals("cctv1", playlist.detail("https://example.com/cctv1.m3u8")!!.tvgId)
        assertEquals(1, playlist.channelCount)
        assertEquals(1, playlist.groupCount)
    }
}
