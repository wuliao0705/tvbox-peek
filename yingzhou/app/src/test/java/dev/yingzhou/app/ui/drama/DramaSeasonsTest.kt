package dev.yingzhou.app.ui.drama

import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaSeasonsTest {
    @Test fun baseTitleStripsSeasonMarkers() {
        assertEquals("山海情深", DramaRules.baseTitle("山海情深 第二季"))
        assertEquals("山海情深", DramaRules.baseTitle("山海情深第3部"))
        assertEquals("River Town", DramaRules.baseTitle("River Town Season 2"))
    }

    @Test fun relatedSeasonsSortedAndExcludeCurrentAndOthers() {
        val current = Vod("2", "山海情深 第二季")
        val found = DramaRules.relatedSeasons(current, listOf(
            Vod("3", "山海情深 第三季"),
            Vod("2", "山海情深 第二季"),
            Vod("1", "山海情深 第一季"),
            Vod("9", "山海情深外传 第一季"),
            Vod("4", "山海情深 第十季"),
        ))
        assertEquals(listOf("1", "3", "4"), found.map { it.vodId })
        assertEquals("第1季", DramaRules.seasonLabel(found[0]))
        assertEquals("第10季", DramaRules.seasonLabel(found[2]))
    }

    @Test fun rankingClassRecognized() {
        assertTrue(DramaRules.isRankingClass("热播榜"))
        assertTrue(DramaRules.isRankingClass("臻果榜"))
        assertTrue(DramaRules.isRankingClass("必看榜"))
        assertFalse(DramaRules.isRankingClass("真人剧"))
        assertFalse(DramaRules.isRankingClass("爱情"))
    }
}
