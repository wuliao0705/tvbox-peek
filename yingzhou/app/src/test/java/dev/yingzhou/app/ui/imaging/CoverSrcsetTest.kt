package dev.yingzhou.app.ui.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

/** srcset 按目标宽选够清的最小候选，小海报不再无条件下载最大图。 */
class CoverSrcsetTest {
    @Test
    fun widthCandidatesChooseSmallestSufficientOrLargestAvailable() {
        val raw = "https://cdn.test/large.jpg 2400w, " +
            "https://cdn.test/small.jpg 320w, https://cdn.test/mid.jpg 960w"
        assertEquals("https://cdn.test/small.jpg", CoverUrl.selectSrcset(raw, 320))
        assertEquals("https://cdn.test/mid.jpg", CoverUrl.selectSrcset(raw, 321))
        assertEquals("https://cdn.test/large.jpg", CoverUrl.selectSrcset(raw, 4000))
    }

    @Test
    fun densityDescriptorsKeepLargestAndMixedUnitsStayUntouched() {
        assertEquals(
            "https://cdn.test/b.jpg",
            CoverUrl.selectSrcset("https://cdn.test/a.jpg 1x, https://cdn.test/b.jpg 2x", 320),
        )
        val mixed = "https://cdn.test/a.jpg 320w, https://cdn.test/b.jpg 2x"
        assertEquals(mixed, CoverUrl.selectSrcset(mixed, 320))
        val plain = "https://cdn.test/image.jpg?crop=1,2"
        assertEquals(plain, CoverUrl.selectSrcset(plain, 320))
    }

    @Test
    fun deferredParsePreservesCandidatesUntilLayoutSizeKnown() {
        val raw = "//cdn.test/a.jpg 320w, //cdn.test/b.jpg 2400w"
        val deferred = CoverUrl.parse(raw, upgrade = false, resolveSrcset = false)
        assertEquals(
            "https://cdn.test/a.jpg",
            CoverUrl.parse(deferred.url, targetWidthPx = 320, upgrade = false).url,
        )
        assertEquals(
            "https://cdn.test/b.jpg",
            CoverUrl.parse(deferred.url, targetWidthPx = 4096, upgrade = false).url,
        )
    }
}
