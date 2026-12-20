package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// 作者：无聊
// 每日推荐兜底（当日种子从榜单池稳定抽 30）+ NAS 直连纯逻辑
// （Subsonic/Emby 地址拼装与 JSON 解析）单测。
class MusicNasDailyTest {

    private fun pool(n: Int): List<MusicSong> = (1..n).map {
        MusicSong(id = "$it", title = "歌$it", artist = "歌手$it",
            source = "kw", pluginId = "builtin")
    }

    @Test fun dailyPicksThirtyStableSameDay() {
        val date = LocalDate.of(2026, 12, 20)
        val first = MusicDailyRecommend.pick(pool(100), date)
        val second = MusicDailyRecommend.pick(pool(100), date)
        assertEquals(30, first.size)
        assertEquals(first.map { it.id }, second.map { it.id })
        assertEquals(30, first.map { it.key }.distinct().size)
    }

    @Test fun dailyChangesNextDayAndPoolOrderIrrelevant() {
        val pool = pool(100)
        val today = MusicDailyRecommend.pick(pool, LocalDate.of(2026, 12, 20))
        val tomorrow = MusicDailyRecommend.pick(pool, LocalDate.of(2026, 12, 21))
        assertNotEquals(today.map { it.id }, tomorrow.map { it.id })
        // 榜单顺序抖动不改变当日抽选结果（按 key 哈希排序）。
        val shuffledPool = MusicDailyRecommend.pick(
            pool.reversed(), LocalDate.of(2026, 12, 20))
        assertEquals(today.map { it.id }, shuffledPool.map { it.id })
    }

    @Test fun dailySmallPoolAndDuplicates() {
        val date = LocalDate.of(2026, 12, 20)
        assertEquals(5, MusicDailyRecommend.pick(pool(5), date).size)
        assertTrue(MusicDailyRecommend.pick(emptyList(), date).isEmpty())
        val dup = pool(10) + pool(10)
        assertEquals(10, MusicDailyRecommend.pick(dup, date).size)
    }

    private val subsonic = NasServer(
        "s1", "家里 NAS", NasKind.SUBSONIC,
        "http://192.168.1.10:4533", "wuliao")
    private val emby = NasServer(
        "s2", "Emby", NasKind.EMBY, "http://192.168.1.10:8096", "wuliao")

    @Test fun normalizeBaseUrl() {
        assertEquals("http://192.168.1.10:4533",
            NasRules.normalizeBaseUrl("192.168.1.10:4533"))
        assertEquals("http://nas.local:4533",
            NasRules.normalizeBaseUrl(" http://nas.local:4533/ "))
        assertEquals("https://music.example.com/navidrome",
            NasRules.normalizeBaseUrl("https://music.example.com/navidrome/"))
        assertNull(NasRules.normalizeBaseUrl(""))
        assertNull(NasRules.normalizeBaseUrl("http://"))
        assertNull(NasRules.normalizeBaseUrl("192.168.1.10: 4533"))
    }

    @Test fun subsonicUrlUsesTokenSaltNotPassword() {
        // OpenSubsonic 文档示例：md5("sesame" + "c19b2d") 已知向量。
        assertEquals("26719a1196d2a940705a59634eb18eab",
            NasRules.md5Hex("sesamec19b2d"))
        val url = NasRules.subsonicUrl(subsonic, "secret", "stream",
            listOf("id" to "42"), salt = "abc123")
        assertTrue(url.startsWith("http://192.168.1.10:4533/rest/stream?"))
        assertTrue(url.contains("u=wuliao"))
        assertTrue(url.contains("t=${NasRules.md5Hex("secretabc123")}"))
        assertTrue(url.contains("s=abc123"))
        assertTrue(url.contains("f=json"))
        assertTrue(url.contains("id=42"))
        assertFalse(url.contains("secret"))
    }

    @Test fun subsonicParseAlbumsSongsAndError() {
        val albumsJson = """{"subsonic-response":{"status":"ok","version":"1.16.1",
            "albumList2":{"album":[
              {"id":"al1","name":"叶惠美","artist":"周杰伦","coverArt":"al1",
               "songCount":11,"year":2003},
              {"id":"","name":"无 id 丢弃"}]}}}"""
        assertNull(NasParse.subsonicError(albumsJson))
        val albums = NasParse.subsonicAlbums(albumsJson) { "cover:$it" }
        assertEquals(1, albums.size)
        assertEquals("叶惠美", albums[0].title)
        assertEquals(11, albums[0].songCount)
        assertEquals("cover:al1", albums[0].cover)

        val albumJson = """{"subsonic-response":{"status":"ok","album":{
            "id":"al1","name":"叶惠美","song":[
              {"id":"s1","title":"晴天","artist":"周杰伦","album":"叶惠美",
               "coverArt":"al1","duration":269}]}}}"""
        val songs = NasParse.subsonicSongs(albumJson, subsonic) { "cover:$it" }
        assertEquals(1, songs.size)
        assertEquals("晴天", songs[0].title)
        assertEquals(269, songs[0].durationSec)
        assertEquals("nas:s1", songs[0].pluginId)
        assertTrue(NasRules.isNasSong(songs[0]))
        assertEquals("s1" to "s1", NasRules.parseSongRaw(songs[0].raw)
            ?.let { it.first to it.second })
        assertFalse(songs[0].raw.contains("password"))

        val searchJson = """{"subsonic-response":{"status":"ok",
            "searchResult3":{"song":[{"id":"s9","title":"夜曲"}]}}}"""
        assertEquals("夜曲",
            NasParse.subsonicSongs(searchJson, subsonic) { "" }[0].title)

        val failed = """{"subsonic-response":{"status":"failed",
            "error":{"code":40,"message":"Wrong username or password"}}}"""
        assertTrue(NasParse.subsonicError(failed)!!.contains("账号或密码"))
        assertTrue(NasParse.subsonicError("<html>")!!.contains("不是 Subsonic"))
    }

    @Test fun embyParseAuthAlbumsSongsAndStream() {
        val auth = NasParse.embyAuth(
            """{"AccessToken":"tok123","User":{"Id":"u1","Name":"wuliao"}}""")
        assertEquals("tok123" to "u1", auth)
        assertNull(NasParse.embyAuth("""{"User":{"Id":"u1"}}"""))

        val albumsJson = """{"Items":[
            {"Id":"al1","Name":"叶惠美","AlbumArtist":"周杰伦",
             "ChildCount":11,"ProductionYear":2003,
             "ImageTags":{"Primary":"abc"}},
            {"Id":"al2","Name":"无图专辑"}]}"""
        val albums = NasParse.embyAlbums(albumsJson) { "cover:$it" }
        assertEquals(2, albums.size)
        assertEquals("cover:al1", albums[0].cover)
        assertEquals("", albums[1].cover)

        val songsJson = """{"Items":[
            {"Id":"s1","Name":"晴天","Artists":["周杰伦"],"Album":"叶惠美",
             "AlbumId":"al1","RunTimeTicks":2690000000},
            {"Id":"s2","Name":"合唱","Artists":["甲","乙"],
             "ImageTags":{"Primary":"x"},"RunTimeTicks":10000000}]}"""
        val songs = NasParse.embySongs(songsJson, emby) { "cover:$it" }
        assertEquals(269, songs[0].durationSec)
        // 歌曲无图回落专辑图；有图用自己的。
        assertEquals("cover:al1", songs[0].cover)
        assertEquals("cover:s2", songs[1].cover)
        assertEquals("甲 / 乙", songs[1].artist)
        assertEquals("nas:s2", songs[0].pluginId)

        val stream = NasRules.embyStreamUrl(emby, "tok123", "s1")
        assertEquals(
            "http://192.168.1.10:8096/Audio/s1/stream?static=true&api_key=tok123",
            stream)
    }
}
