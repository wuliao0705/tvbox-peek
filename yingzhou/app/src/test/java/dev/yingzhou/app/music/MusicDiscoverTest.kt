package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
// 听歌全修单测：内置酷我榜单兜底、推荐区合并、切歌下标、暂停意图默认值。
class MusicDiscoverTest {

    @Test fun builtinKuwoChartsForLxOnlyFallback() {
        val groups = KuwoSearch.builtinTopGroups()
        assertEquals(1, groups.size)
        assertEquals(listOf("93", "16", "17", "145", "153", "104", "105", "106"),
            groups[0].items.map { it.id })
        assertTrue(groups[0].items.all { it.isTopList })
        assertTrue(groups[0].items.all { KuwoSearch.isBuiltinSheet(it) })
        assertTrue(KuwoSearch.bangUrl("93").contains("kbangserver.kuwo.cn"))
        assertTrue(KuwoSearch.bangUrl("93", page = 2).contains("pn=1"))
        assertTrue(KuwoSearch.bangUrl("16").contains("id=16"))
    }

    @Test fun parseBangSongsPlayableViaLxKw() {
        val json = """{"total":2,"musiclist":[
            {"id":"228908","name":"晴天","artist":"周杰伦","album":"叶惠美",
             "duration":"1","song_duration":"269","hasLossless":true},
            {"musicrid":"MUSIC_123","NAME":"用大写字段","ARTIST":"歌手",
             "DURATION":"200","MVPIC":"324/s4s75/52/1458871193.jpg"},
            {"id":"","name":"无 id 丢弃"},
            {"id":"9","name":""}
        ]}"""
        val songs = KuwoSearch.parseBang(json)
        assertEquals(2, songs.size)
        assertEquals("228908", songs[0].id)
        assertEquals("kw", songs[0].source)
        assertEquals(KuwoSearch.PLUGIN_ID, songs[0].pluginId)
        assertEquals(listOf("128k", "320k", "flac"), songs[0].qualities)
        assertEquals(269, songs[0].durationSec)
        // 榜单歌必须能映射到洛雪 kw 取链/歌词。
        assertEquals("kw", MusicJsonParser.lxSourceFor(songs[0].source))
        assertEquals("123", songs[1].id)
        assertEquals(listOf("128k", "320k"), songs[1].qualities)
        // MVPIC 是 MV 截图死链（拼 albumcover 404），不认作封面，仓储层 rid_pic 补图。
        assertEquals("", songs[1].cover)
        assertTrue(KuwoSearch.parseBang("不是 json").isEmpty())
        assertTrue(KuwoSearch.parseBang("""{"musiclist":[]}""").isEmpty())
    }

    @Test fun recommendMergeDedupOrderAndLimit() {
        fun song(id: String) = MusicSong(id = id, title = "歌$id",
            pluginId = "p", source = "kw")
        val merged = MusicRecommend.merge(
            favorites = listOf(song("1"), song("2")),
            history = listOf(song("2"), song("3")),
            playlistSongs = listOf(song("3"), song("4"), song("5")),
            limit = 4,
        )
        assertEquals(listOf("1", "2", "3", "4"), merged.map { it.id })
        assertTrue(MusicRecommend.merge(emptyList(), emptyList(),
            emptyList()).isEmpty())
        assertTrue(MusicRecommend.merge(listOf(song("1")), emptyList(),
            emptyList(), limit = 0).isEmpty())
        assertTrue(MusicRecommend.subtitle(true, "").contains("收藏"))
        assertTrue(MusicRecommend.subtitle(false, "酷我飙升榜")
            .contains("酷我飙升榜"))
    }

    @Test fun queueNavNextPrevious() {
        // 顺序：中间下一首、末尾手动绕回、末尾自动停。
        assertEquals(1, MusicQueueNav.nextIndex(3, 0,
            MusicRepeatMode.SEQUENCE, auto = false))
        assertEquals(0, MusicQueueNav.nextIndex(3, 2,
            MusicRepeatMode.SEQUENCE, auto = false))
        assertEquals(-1, MusicQueueNav.nextIndex(3, 2,
            MusicRepeatMode.SEQUENCE, auto = true))
        assertEquals(-1, MusicQueueNav.nextIndex(0, -1,
            MusicRepeatMode.SEQUENCE, auto = false))
        // 随机：不重复当前首。
        assertEquals(1, MusicQueueNav.nextIndex(3, 0,
            MusicRepeatMode.SHUFFLE, auto = false, randomIndex = { 0 }))
        assertEquals(2, MusicQueueNav.nextIndex(3, 0,
            MusicRepeatMode.SHUFFLE, auto = false, randomIndex = { 2 }))
        // 上一首：首首绕到末尾。
        assertEquals(2, MusicQueueNav.previousIndex(3, 0))
        assertEquals(0, MusicQueueNav.previousIndex(3, 1))
        assertEquals(-1, MusicQueueNav.previousIndex(0, -1))
        assertFalse(MusicPlayerState().wantPlay)
    }
}
