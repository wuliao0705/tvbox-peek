package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
// 听歌全修单测：无内置音源、推荐区合并、切歌下标、暂停意图默认值。
class MusicDiscoverTest {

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
