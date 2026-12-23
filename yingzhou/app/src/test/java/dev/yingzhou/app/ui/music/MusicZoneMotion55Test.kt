package dev.yingzhou.app.ui.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 优化55·路D：音乐页签方向/封面网格列数/动效规格。本机无 Java，未运行。
class MusicZoneMotion55Test {
    @Test fun tabDirection() {
        assertEquals(1, musicTabMotionDirection(0, 2))
        assertEquals(-1, musicTabMotionDirection(3, 1))
        assertEquals(0, musicTabMotionDirection(1, 1))
    }

    @Test fun coverGridColumns() {
        assertEquals(2, musicCoverGridColumns(360))
        assertEquals(2, musicCoverGridColumns(599))
        assertEquals(3, musicCoverGridColumns(720))
        assertEquals(4, musicCoverGridColumns(900))
        assertEquals(4, musicCoverGridColumns(1280))
    }

    @Test fun motionHierarchy() {
        // 层级越深动效越大：页签 < 子页上推 < 播放页展开。
        assertTrue(MUSIC_TAB_ENTER_MS < MUSIC_PUSH_ENTER_MS)
        assertTrue(MUSIC_PUSH_ENTER_MS <= MUSIC_PLAYER_EXPAND_MS)
        assertTrue(MUSIC_TAB_RISE_DP < MUSIC_PUSH_RISE_DP)
        assertTrue(MUSIC_PUSH_RISE_DP < MUSIC_PLAYER_EXPAND_RISE_DP)
        assertTrue(MUSIC_PLAYER_EXPAND_MS in 200..450)
    }
}
