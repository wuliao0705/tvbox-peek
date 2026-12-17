package dev.yingzhou.app.music

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 封面 picUrl 兜底链 + 歌词翻译/设置（纯逻辑）。 */
class MusicCoverLyricTest {

    @Test fun coverExtractsPicUrlAndNested() {
        assertEquals("https://img.example/a.jpg",
            MusicCover.extract(JSONObject(
                """{"picUrl":"https://img.example/a.jpg"}""")))
        assertEquals("https://img.example/b.jpg",
            MusicCover.extract(JSONObject(
                """{"album":{"picUrl":"https://img.example/b.jpg"}}""")))
        assertEquals("https://img.example/c.jpg",
            MusicCover.extract(JSONObject(
                """{"al":{"picUrl":"https://img.example/c.jpg"}}""")))
        // 旧收藏 cover 为空、raw 里有 picUrl 时能救回。
        assertEquals("https://img.example/d.jpg",
            MusicCover.fromRaw("""{"picUrl":"https://img.example/d.jpg"}"""))
        // 插件搜索结果直接带 picUrl 时 song.cover 不再为空。
        val songs = MusicJsonParser.songs(
            """{"data":[{"id":"1","title":"歌","picUrl":"https://img.example/e.jpg"}]}""",
            "p1", "网易云音乐")
        assertEquals("https://img.example/e.jpg", songs[0].cover)
    }

    @Test fun coverNormalizeShapes() {
        assertEquals("https://img.example/a.jpg",
            MusicCover.normalize("//img.example/a.jpg"))
        assertEquals("https://img2.kuwo.cn/star/albumcover/120/x.jpg",
            MusicCover.normalize("120/x.jpg"))
        assertEquals("https://img2.kuwo.cn/star/albumcover/120/x.jpg",
            MusicCover.normalize("star/albumcover/120/x.jpg"))
        assertEquals("https://img.example/a.jpg",
            MusicCover.normalize("\"https://img.example/a.jpg\""))
        assertEquals("", MusicCover.normalize("null"))
        assertEquals("", MusicCover.normalize("relative/path"))
        assertEquals("", MusicCover.normalize(""))
        assertEquals(listOf("https://a/1.jpg", "https://b/2.jpg"),
            MusicCover.candidates("https://a/1.jpg", "",
                "https://a/1.jpg", "//b/2.jpg"))
    }

    @Test fun lxPicResponseShapes() {
        assertEquals("https://img.example/a.jpg",
            MusicCover.parsePicResponse("\"https://img.example/a.jpg\""))
        assertEquals("https://img.example/b.jpg",
            MusicCover.parsePicResponse(
                """{"picUrl":"https://img.example/b.jpg"}"""))
        assertEquals("https://img.example/c.jpg",
            MusicCover.parsePicResponse(
                """{"url":"https://img.example/c.jpg"}"""))
        assertEquals("https://img.example/d.jpg",
            MusicCover.parsePicResponse(
                """{"data":{"picUrl":"https://img.example/d.jpg"}}"""))
        assertEquals("", MusicCover.parsePicResponse("{}"))
    }

    @Test fun kuwoCoverFallbackShapes() {
        assertEquals("https://img1.kuwo.cn/star/albumcover/120/x.jpg",
            MusicCover.kuwoSongInfoPic(
                """{"data":{"songinfo":{"pic":"https://img1.kuwo.cn/star/albumcover/120/x.jpg"},"lrclist":[]}}"""))
        val songs = listOf(
            MusicSong(id = "1", title = "晴天", artist = "别人",
                cover = "https://img.example/wrong.jpg"),
            MusicSong(id = "2", title = "晴 天", artist = "周杰伦",
                cover = "https://img.example/right.jpg"),
            MusicSong(id = "3", title = "稻香", artist = "周杰伦",
                cover = "https://img.example/other.jpg"),
        )
        assertEquals("https://img.example/right.jpg",
            MusicCover.matchKuwoCover(songs, "晴天", "周杰伦"))
        // 歌手对不上宁可占位，不贴错图。
        assertEquals("",
            MusicCover.matchKuwoCover(songs, "晴天", "不存在的歌手"))
        assertEquals("",
            MusicCover.matchKuwoCover(songs, "没有这首", "周杰伦"))
    }

    @Test fun kuwoPicAndLyricUrls() {
        // MVPIC 死链不认；封面走 rid_pic，歌词走 http 接口。
        val songs = KuwoSearch.parse(
            """{"abslist":[{"MUSICRID":"MUSIC_6672344","NAME":"多幸运",
            "ARTIST":"韩安旭","ALBUM":"多幸运","DURATION":"249",
            "MVPIC":"324/57/97/262935670.jpg"}]}""")
        assertEquals("", songs[0].cover)
        assertTrue(KuwoSearch.picUrl("6672344")
            .contains("artistpicserver.kuwo.cn"))
        assertEquals(
            "http://img1.kwcdn.kuwo.cn/star/albumcover/500/a.jpg",
            KuwoSearch.parsePicUrl(
                "http://img1.kwcdn.kuwo.cn/star/albumcover/500/a.jpg\n"))
        // 酷我图床不升 https（证书不匹配）。
        assertEquals(
            listOf("http://img1.kwcdn.kuwo.cn/star/albumcover/500/a.jpg"),
            MusicCover.candidates(
                "http://img1.kwcdn.kuwo.cn/star/albumcover/500/a.jpg"))
        assertTrue(KuwoSearch.lyricUrl("6672344")
            .startsWith("http://m.kuwo.cn/"))
        assertTrue(KuwoSearch.parseLyric(
            """{"data":{"lrclist":[{"time":"11.79","lineLyric":"多幸运"}]}}""")
            .contains("多幸运"))
    }

    @Test fun lyricFullKeepsTranslation() {
        val mf = MusicJsonParser.lyricFull(
            """{"rawLrc":"[00:01.00]hello","translation":"[00:01.00]你好"}""")
        assertEquals("[00:01.00]hello", mf.raw)
        assertEquals("[00:01.00]你好", mf.translation)
        val lx = MusicJsonParser.lyricFull(
            """{"lyric":"[00:02.00]world","tlyric":"[00:02.00]世界"}""")
        assertEquals("[00:02.00]world", lx.raw)
        assertEquals("[00:02.00]世界", lx.translation)
        assertTrue(MusicJsonParser.lyricFull("{}").isBlank)
    }

    @Test fun lyricMergeAttachesTranslation() {
        val lines = LrcParser.merge(
            "[00:01.00]hello\n[00:05.00]world\n[00:09.00]again",
            "[00:01.00]你好\n[00:05.40]世界",
        )
        assertEquals(3, lines.size)
        assertEquals("你好", lines[0].translation)
        // 400ms 偏差内最近行也挂上。
        assertEquals("世界", lines[1].translation)
        assertEquals("", lines[2].translation)
        // 无翻译等价于普通解析。
        assertEquals(LrcParser.parse("[00:01.00]a"),
            LrcParser.merge("[00:01.00]a", ""))
    }

    @Test fun lyricSettingsClamped() {
        val s = LyricSettings(fontSizeSp = 99f, lineSpacing = 0.1f).clamped()
        assertEquals(LyricSettings.MAX_FONT_SP, s.fontSizeSp)
        assertEquals(LyricSettings.MIN_LINE_SPACING, s.lineSpacing)
        val d = LyricSettings()
        assertTrue(d.autoScroll && d.showTranslation)
        assertEquals(d, d.clamped())
    }
}
