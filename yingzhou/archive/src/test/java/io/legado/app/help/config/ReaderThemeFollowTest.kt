package io.legado.app.help.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 17 正文跟随：出厂色才替换，自选色与无投影时原样。 */
class ReaderThemeFollowTest {

    @Test fun normalizeForms() {
        assertEquals("#FF3C3F43", ReaderThemeFollow.normalize("#3c3f43"))
        assertEquals("#FF3C3F43", ReaderThemeFollow.normalize("#FF3C3F43"))
        assertEquals("#FFFFFFFF", ReaderThemeFollow.normalize("#FFF"))
        assertNull(ReaderThemeFollow.normalize("bg.png"))
        assertNull(ReaderThemeFollow.normalize(""))
        assertNull(ReaderThemeFollow.normalize(null))
    }

    @Test fun stockDetection() {
        assertTrue(ReaderThemeFollow.isStockBg("#3C3F43", night = true))
        assertTrue(ReaderThemeFollow.isStockBg("#000000", night = true))
        assertTrue(ReaderThemeFollow.isStockBg("#ffc0edc6", night = false))
        assertFalse(ReaderThemeFollow.isStockBg("#17131F", night = true))
        assertTrue(ReaderThemeFollow.isStockText("#ADADAD", night = true))
        assertFalse(ReaderThemeFollow.isStockText("#D2D4D8", night = true))
        assertTrue(ReaderThemeFollow.isStockAccent("#FE4D55", night = true))
        assertFalse(ReaderThemeFollow.isStockAccent("#CDB4FF", night = true))
    }

    @Test fun followOnlyStock() {
        // 出厂灰底 -> 投影夜航底；自选底 -> 不动；无投影 -> 不动。
        assertEquals("#FF14101D", ReaderThemeFollow.followBg("#3C3F43", true, "#FF14101D"))
        assertEquals("#123456", ReaderThemeFollow.followBg("#123456", true, "#FF14101D"))
        assertEquals("#3C3F43", ReaderThemeFollow.followBg("#3C3F43", true, null))
        assertEquals("#FFD2D4D8", ReaderThemeFollow.followText("#ADADAD", true, "#FFD2D4D8"))
        assertEquals("#00FF00", ReaderThemeFollow.followText("#00FF00", true, "#FFD2D4D8"))
        assertEquals("#FFCDB4FF", ReaderThemeFollow.followAccent("#FE4D55", true, "#FFCDB4FF"))
    }
}
