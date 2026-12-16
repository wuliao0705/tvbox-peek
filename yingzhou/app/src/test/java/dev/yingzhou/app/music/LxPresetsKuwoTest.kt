package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
class LxPresetsKuwoTest {
    @Test fun presetsCompleteAndCandidatesOrdered() {
        assertEquals(17, LxSourcePresets.ALL.size)
        assertEquals(17, LxSourcePresets.valid().size)
        assertEquals(17, LxSourcePresets.ALL.map { it.slug }.distinct().size)
        LxSourcePresets.ALL.forEach { preset ->
            assertTrue(preset.rawUrl.startsWith("https://raw.githubusercontent.com/pdone/lx-music-source/main/"))
            assertTrue(preset.mirrorUrl.startsWith("https://gh-proxy.org/"))
            assertEquals(preset.rawUrl, preset.candidates().first())
            assertEquals(preset.mirrorUrl, preset.candidates(preferMirror = true).first())
            assertEquals(2 + LxSourcePresets.FALLBACK_MIRRORS.size, preset.candidates().size)
        }
        assertTrue(LxSourcePresets.ALL.any { it.slug == "xinghai" })
    }

    @Test fun kuwoSearchParsesSongsForLxPlayback() {
        val json = """{"abslist":[{"MUSICRID":"MUSIC_228908","NAME":"晴天","ARTIST":"周杰伦",
            "ALBUM":"叶惠美","DURATION":"269","MVPIC":"324/s4s75/52/1458871193.jpg",
            "MINFO":"level:h,bitrate:128,format:mp3;level:p,bitrate:320,format:mp3;level:ff,bitrate:2000,format:flac"}]}"""
        val songs = KuwoSearch.parse(json)
        assertEquals(1, songs.size)
        assertEquals("228908", songs[0].id)
        assertEquals("kw", songs[0].source)
        assertEquals(KuwoSearch.PLUGIN_ID, songs[0].pluginId)
        assertEquals(listOf("128k", "320k", "flac"), songs[0].qualities)
        assertEquals("kw", MusicJsonParser.lxSourceFor(songs[0].source))
        assertTrue(KuwoSearch.searchUrl("晴天 周杰伦").contains("search.kuwo.cn"))
    }
}
