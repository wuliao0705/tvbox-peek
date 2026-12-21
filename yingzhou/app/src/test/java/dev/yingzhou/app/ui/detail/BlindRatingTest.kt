package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.ui.appearance.AppearanceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 评分盲开纯逻辑：默认关、开且未揭示才蒙罩、评分/简介分开记揭示、
 * 换片换键重新盲开、蒙罩文案不带分数。未编译环境下云端构建时跑。
 */
class BlindRatingTest {

    @Test
    fun `默认关闭不蒙罩`() {
        assertFalse(AppearanceState().blindRatingEnabled)
        assertFalse(AppearanceState().normalized().blindRatingEnabled)
        assertFalse(blindShouldVeil(enabled = false, revealed = false))
        assertFalse(blindShouldVeil(enabled = false, revealed = true))
    }

    @Test
    fun `开启未揭示蒙罩揭示后不蒙`() {
        assertTrue(blindShouldVeil(enabled = true, revealed = false))
        assertFalse(blindShouldVeil(enabled = true, revealed = true))
        assertTrue(AppearanceState(blindRatingEnabled = true)
            .normalized().blindRatingEnabled)
    }

    @Test
    fun `评分与简介揭示键互不串`() {
        val rating = blindRevealKey(BlindSection.RATING, "vod-1")
        val overview = blindRevealKey(BlindSection.OVERVIEW, "vod-1")
        assertTrue(rating != overview)
        // 换片/换简介身份即换键，重新盲开；同身份稳定。
        assertEquals(rating, blindRevealKey(BlindSection.RATING, " vod-1 "))
        assertTrue(rating != blindRevealKey(BlindSection.RATING, "vod-2"))
    }

    @Test
    fun `蒙罩文案只说分区不露内容`() {
        assertEquals("评分已盲开", blindVeilTitle(BlindSection.RATING))
        assertEquals("简介已盲开", blindVeilTitle(BlindSection.OVERVIEW))
        assertFalse(BlindSection.RATING.hint.any { it.isDigit() })
    }
}
