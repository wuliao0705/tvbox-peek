package dev.yingzhou.app.ui.medialist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 卡片图全图规则：前景完整显示、文字在图外、图内无底部渐变。 */
class CardArtworkRulesTest {

    @Test
    fun `前景恒完整显示且说明文字在图外下方`() {
        assertTrue(CardArtworkRules.FOREGROUND_FIT)
        assertTrue(CardArtworkRules.CAPTION_BELOW_ARTWORK)
        assertEquals(0f, CardArtworkRules.BOTTOM_SCRIM_FRACTION, 0f)
    }

    @Test
    fun `氛围底随日夜主题收放`() {
        assertTrue(CardArtworkRules.backdropAlpha(true) > CardArtworkRules.backdropAlpha(false))
        assertTrue(CardArtworkRules.themeVeilAlpha(true) > CardArtworkRules.themeVeilAlpha(false))
    }

    @Test
    fun `竖海报进横卡完整显示不裁切`() {
        // 16:9 卡框 320x180，2:3 竖海报：高贴满、宽按比例收窄。
        val (w, h) = CardArtworkRules.fitSize(320f, 180f, 2f / 3f)
        assertEquals(120f, w, .01f)
        assertEquals(180f, h, .01f)
    }

    @Test
    fun `横剧照进竖卡完整显示不裁切`() {
        // 2:3 卡框 120x180，16:9 横图：宽贴满、高按比例收矮。
        val (w, h) = CardArtworkRules.fitSize(120f, 180f, 16f / 9f)
        assertEquals(120f, w, .01f)
        assertEquals(67.5f, h, .01f)
    }

    @Test
    fun `同比例贴满且非法入参回零`() {
        val (w, h) = CardArtworkRules.fitSize(120f, 180f, 2f / 3f)
        assertEquals(120f, w, .01f)
        assertEquals(180f, h, .01f)
        assertEquals(0f to 0f, CardArtworkRules.fitSize(0f, 180f, 1f))
        assertEquals(0f to 0f, CardArtworkRules.fitSize(120f, 180f, 0f))
    }
}
