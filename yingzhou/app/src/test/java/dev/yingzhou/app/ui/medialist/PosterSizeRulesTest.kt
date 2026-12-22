package dev.yingzhou.app.ui.medialist

import org.junit.Assert.assertEquals
import org.junit.Test

/** 优化23：海报解码分档——列表小图走小档，标准网格仍 360 与预取同键。 */
class PosterSizeRulesTest {

    @Test
    fun listThumbUsesSmallBucket() {
        // 64/68dp 列表行 × 约 2.75 密度 ≈ 176-187px → 180/270 档，
        // 不再恒定 360 解码（像素量约四分之一到一半）。
        assertEquals(180, PosterSizeRules.bucketWidthPx(64f, 2.75f))
        assertEquals(270, PosterSizeRules.bucketWidthPx(68f, 2.75f))
    }

    @Test
    fun standardGridKeepsPrefetchBucket() {
        // 约 110dp 网格卡 × 3 密度 = 330px → 360 档，
        // 与 CoverUrl.prefetch 的 360×540 同键命中。
        assertEquals(360, PosterSizeRules.bucketWidthPx(110f, 3f))
        assertEquals(540, PosterSizeRules.bucketHeightPx(360))
    }

    @Test
    fun largeCardCapsAtTopBucket() {
        assertEquals(540, PosterSizeRules.bucketWidthPx(200f, 3f))
        assertEquals(540, PosterSizeRules.bucketWidthPx(400f, 3f))
    }

    @Test
    fun invalidInputFallsBackToStandard() {
        assertEquals(360, PosterSizeRules.bucketWidthPx(0f, 3f))
        assertEquals(360, PosterSizeRules.bucketWidthPx(110f, 0f))
        assertEquals(360, PosterSizeRules.bucketWidthPx(Float.NaN, 3f))
    }
}
