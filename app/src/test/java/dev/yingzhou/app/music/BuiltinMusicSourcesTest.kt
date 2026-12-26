package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinMusicSourcesTest {
    @Test fun audiusParseStreamableOnly() {
        val json = """{"data":[
          {"id":"YmJWK","title":"lofi mix","duration":1690,"genre":"Electronic",
           "is_streamable":true,"is_stream_gated":false,
           "artwork":{"480x480":"https://img/480.jpg"},
           "stream":{"url":"https://cdn/stream?sig=1"},
           "user":{"name":"omgkirby"}},
          {"id":"gated","title":"gated","is_streamable":true,
           "is_stream_gated":true,"stream":{"url":"https://cdn/x"},
           "user":{"name":"a"}},
          {"id":"nostream","title":"no","is_streamable":true,"user":{"name":"b"}}
        ]}"""
        val songs = BuiltinMusicSources.parseAudius(json)
        assertEquals(1, songs.size)
        assertEquals("omgkirby", songs[0].artist)
        assertEquals(listOf("320k"), songs[0].qualities)
        assertEquals("https://cdn/stream?sig=1",
            BuiltinMusicSources.streamUrlOf(songs[0]))
        assertTrue(BuiltinMusicSources.isBuiltin(songs[0].pluginId))
    }

    @Test fun audiusStreamRefreshParse() {
        val json = """{"data":{"id":"x","stream":{"url":"https://cdn/fresh"}}}"""
        assertEquals("https://cdn/fresh",
            BuiltinMusicSources.parseAudiusStream(json))
    }

    @Test fun openverseParseJamendo320() {
        val json = """{"results":[
          {"id":"u1","title":"Ambient","creator":"BDK","duration":142000,
           "url":"https://prod-1.storage.jamendo.com/?trackid=1&format=mp31",
           "thumbnail":"https://img/t.jpg","license":"by-nc",
           "audio_set":{"title":"Album"}},
          {"id":"u2","title":"bad","creator":"x","url":""}
        ]}"""
        val songs = BuiltinMusicSources.parseOpenverse(json)
        assertEquals(1, songs.size)
        assertEquals(142, songs[0].durationSec)
        assertTrue("format=mp32" in BuiltinMusicSources.streamUrlOf(songs[0]))
    }

    @Test fun kuwoLyricAndPicFallbackParse() {
        // 仓储层酷我歌词/封面兜底的纯解析（接线在 MusicRepository）。
        val lrc = KuwoSearch.parseLyric(
            """{"data":{"lrclist":[{"time":"2.25","lineLyric":"第一行"},
            {"time":"65.5","lineLyric":"第二行"}]}}""")
        assertEquals("[00:02.25]第一行\n[01:05.50]第二行", lrc)
        assertTrue("musicId=228908" in KuwoSearch.lyricUrl("228908"))
        assertTrue("rid=228908" in KuwoSearch.picUrl("228908"))
        assertEquals("http://img.example/a.jpg",
            KuwoSearch.parsePicUrl("http://img.example/a.jpg\n"))
    }

    @Test fun urlsEncoded() {
        assertTrue("query=lofi+house" in
            BuiltinMusicSources.audiusSearchUrl("lofi house"))
        assertTrue("category=music" in
            BuiltinMusicSources.openverseSearchUrl("ambient"))
    }
}
