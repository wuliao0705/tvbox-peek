package dev.yingzhou.app.ui.music

import org.junit.Assert.assertEquals
import org.junit.Test

/** 全页设计升级：音乐紧凑令牌。本机无 JDK，未运行。 */
class MusicCompactDesignTest {
    @Test fun compactTokens() {
        assertEquals(16, MUSIC_PAGE_MARGIN_DP)
        assertEquals(12, MUSIC_CARD_PADDING_DP)
        assertEquals(8, MUSIC_CARD_GAP_DP)
        assertEquals(12, musicRadiusDp(10))
        assertEquals(17f, musicTitleSp(20f), 0f)
        assertEquals(20f, musicTitleSp(29f, hero = true), 0f)
        assertEquals(15f, MUSIC_SECTION_TITLE_SP, 0f)
        assertEquals(18f, MUSIC_LYRIC_SP, 0f)
        assertEquals(58, MUSIC_SOURCE_ROW_MIN_DP)
        assertEquals(58, MUSIC_MINE_ENTRY_MIN_DP)
    }
}
