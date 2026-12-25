package dev.yingzhou.app.music

import dev.yingzhou.app.ui.NavTabs
import dev.yingzhou.app.ui.music.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicZoneTest {

    @Test fun parseSearchSongsKeepsRawAndPlugin() {
        val json = """{"isEnd":false,"data":[
            {"id":"MUSIC_123","title":"晴天","artist":"周杰伦","album":"叶惠美",
             "artwork":"https://img.example/1.jpg","duration":269,
             "qualities":{"128k":{},"320k":{},"flac":{}}},
            {"id":"","title":"无 id 应丢弃"},
            {"id":"9","name":"用 name 字段","singer":"歌手"}
        ]}"""
        val songs = MusicJsonParser.songs(json, "musicfree:酷我音乐", "酷我音乐")
        assertEquals(2, songs.size)
        assertEquals("MUSIC_123", songs[0].id)
        assertEquals(listOf("128k", "320k", "flac"), songs[0].qualities)
        assertEquals("musicfree:酷我音乐", songs[0].pluginId)
        assertTrue(songs[0].raw.contains("MUSIC_123"))
        assertEquals("用 name 字段", songs[1].title)
        assertEquals("歌手", songs[1].artist)
        assertFalse(MusicJsonParser.isEnd(json))
    }

    @Test fun parseTopGroupsAndSheets() {
        val top = """[{"title":"官方榜","data":[
            {"id":"16","title":"酷我飙升榜","coverImg":"https://img.example/t.jpg"}]}]"""
        val groups = MusicJsonParser.topGroups(top, "p1", "酷我音乐")
        assertEquals(1, groups.size)
        assertEquals("官方榜", groups[0].title)
        assertTrue(groups[0].items[0].isTopList)

        val sheets = MusicJsonParser.sheets(
            """{"isEnd":true,"data":[{"id":"s1","title":"歌单","playCount":99}]}""",
            "p1", "酷我音乐")
        assertEquals(1, sheets.size)
        assertFalse(sheets[0].isTopList)
        assertEquals(99L, sheets[0].playCount)
    }

    @Test fun parseMediaAndLyric() {
        val media = MusicJsonParser.media(
            """{"url":"https://cdn.example/a.mp3","headers":{"Referer":"https://x/"}}""",
            "320k")
        assertEquals("https://cdn.example/a.mp3", media?.url)
        assertEquals("https://x/", media?.headers?.get("Referer"))
        assertEquals("https://cdn.example/b.mp3",
            MusicJsonParser.media("\"https://cdn.example/b.mp3\"", "128k")?.url)
        assertNull(MusicJsonParser.media("""{"url":""}""", "128k"))
        assertEquals("[00:01.00]词",
            MusicJsonParser.lyric("""{"rawLrc":"[00:01.00]词"}"""))
        // 酷我 rawLrc 是整份 LRC 的 base64（带 tp=content 文件头）
        assertEquals("[00:01.00]第一句\n[00:05.00]第二句",
            MusicJsonParser.lyric("""{"rawLrc":"dHA9Y29udGVudA0KcGF0aD0xMjMNClswMDowMS4wMF3nrKzkuIDlj6UNClswMDowNS4wMF3nrKzkuozlj6U="}"""))
    }

    @Test fun lxSourceMapping() {
        assertEquals("kw", MusicJsonParser.lxSourceFor("酷我音乐"))
        assertEquals("wy", MusicJsonParser.lxSourceFor("网易云音乐"))
        assertEquals("tx", MusicJsonParser.lxSourceFor("QQ音乐"))
        assertNull(MusicJsonParser.lxSourceFor("bilibili"))
    }

    @Test fun songJsonRoundTrip() {
        val song = MusicSong(id = "1", title = "歌", artist = "人",
            qualities = listOf("320k"), pluginId = "p1", raw = """{"id":"1"}""",
            source = "酷我音乐")
        val decoded = MusicSongJson.decodeList(MusicSongJson.encodeList(listOf(song)))
        assertEquals(listOf(song), decoded)
    }

    @Test fun musicTabFixedNotHideable() {
        // 删插件模式：底栏固定六键，音乐原生直达、不可隐藏；
        // 存量 hidden_nav 里有 music 也一律忽略，不摘键不回退主页。
        assertEquals(
            listOf("home", "reading", "live", "music", "drama", "settings"),
            NavTabs.ALL)
        assertFalse("music" in NavTabs.HIDEABLE)
        assertEquals("音乐", NavTabs.LABELS["music"])
        assertTrue("music" in NavTabs.visible(setOf("music")))
        assertTrue("music" in NavTabs.visible(emptySet()))
        assertEquals(emptySet<String>(), NavTabs.parseHidden("music,home"))
        assertEquals("music", NavTabs.resolveSelected("music", setOf("music")))
        assertEquals("music", NavTabs.resolveSelected("music", emptySet()))
    }

    @Test fun formatDurationMs() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("0:00", formatDuration(-5_000))
        assertEquals("3:05", formatDuration(185_000))
        assertEquals("59:59", formatDuration(3_599_000))
        assertEquals("1:00:00", formatDuration(3_600_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }
}
