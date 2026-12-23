package dev.yingzhou.app.ui.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 内页重设53·路C：音乐横竖屏列数/详情双栏/空态文案。本机无 Java，未运行。
class MusicInnerRules53Test {
    @Test fun listColumns() {
        assertEquals(1, musicListColumns(360))
        assertEquals(1, musicListColumns(719))
        assertEquals(2, musicListColumns(720))
    }

    @Test fun albumColumns() {
        assertEquals(2, musicAlbumColumns(360))
        assertEquals(3, musicAlbumColumns(600))
        assertEquals(4, musicAlbumColumns(900))
    }

    @Test fun detailTwoPaneOnlyWideLandscape() {
        assertTrue(musicDetailTwoPane(900, 420))
        assertFalse(musicDetailTwoPane(420, 900))
        assertFalse(musicDetailTwoPane(700, 400))
        assertFalse(musicDetailTwoPane(800, 800))
    }

    @Test fun sheetEmptyWording() {
        assertEquals("这个榜单暂时没有歌", musicSheetEmptyTitle(isTopList = true))
        assertEquals("这个歌单暂时没有歌", musicSheetEmptyTitle(isTopList = false))
        assertEquals("换个歌单看看，或稍后重试。", musicSheetEmptyHint(isTopList = false))
    }

    @Test fun minTouch() {
        assertEquals(48, MUSIC_INNER_MIN_TOUCH_DP)
    }
}
