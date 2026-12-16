package dev.yingzhou.app.ui.imaging

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverHiResTest {
    @Test fun doubanSmallPosterUpgrades() {
        assertEquals(
            "https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg",
            CoverHiRes.upgrade("https://img9.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg"))
        assertEquals(
            "https://img3.doubanio.com/view/subject/l/public/s1.jpg",
            CoverHiRes.upgrade("https://img3.doubanio.com/view/subject/s/public/s1.jpg"))
    }

    @Test fun tmdbAndBangumiUpgrade() {
        assertEquals("https://image.tmdb.org/t/p/w780/a.jpg",
            CoverHiRes.upgrade("https://image.tmdb.org/t/p/w342/a.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg",
            CoverHiRes.upgrade("https://image.tmdb.org/t/p/w780/b.jpg"))
        assertEquals("https://lain.bgm.tv/pic/cover/l/1.jpg",
            CoverHiRes.upgrade("https://lain.bgm.tv/pic/cover/s/1.jpg"))
    }

    @Test fun processParamsScaleUpCapped() {
        assertEquals("https://cdn.example.com/a.jpg?imageView2/1/w/720/h/720",
            CoverHiRes.upgrade("https://cdn.example.com/a.jpg?imageView2/1/w/240/h/360"))
        assertEquals("https://cdn.example.com/a.jpg?x-oss-process=image/resize,w_720",
            CoverHiRes.upgrade("https://cdn.example.com/a.jpg?x-oss-process=image/resize,w_120"))
        // 已够大不动。
        assertEquals("https://cdn.example.com/a.jpg?imageView2/1/h/900",
            CoverHiRes.upgrade("https://cdn.example.com/a.jpg?imageView2/1/h/900"))
    }

    @Test fun unknownAndNonHttpUntouched() {
        assertEquals("https://cdn.example.com/pic/1.jpg?w=120&sign=abc",
            CoverHiRes.upgrade("https://cdn.example.com/pic/1.jpg?w=120&sign=abc"))
        assertEquals("data:image/png;base64,AA==",
            CoverHiRes.upgrade("data:image/png;base64,AA=="))
        assertEquals("https://cdn.example.com/a.jpg",
            CoverHiRes.upgrade("https://cdn.example.com/a_thumb.jpg"))
    }

    @Test fun smallTargetPicksSmallTier() {
        // 列表海报约 330px：不再下 w780/l 档。
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg",
            CoverHiRes.upgrade("https://image.tmdb.org/t/p/w780/a.jpg", targetWidthPx = 330))
        assertEquals("https://img9.doubanio.com/view/photo/s_ratio_poster/public/p1.jpg",
            CoverHiRes.upgrade("https://img9.doubanio.com/view/photo/l_ratio_poster/public/p1.jpg", targetWidthPx = 330))
        assertEquals("https://lain.bgm.tv/pic/cover/c/1.jpg",
            CoverHiRes.upgrade("https://lain.bgm.tv/pic/cover/l/1.jpg", targetWidthPx = 330))
        assertEquals("https://cdn.example.com/a.jpg?imageView2/1/w/330",
            CoverHiRes.upgrade("https://cdn.example.com/a.jpg?imageView2/1/w/120", targetWidthPx = 330))
        // 小目标保留缩略图本身；大目标才去 thumb 后缀。
        assertEquals("https://cdn.example.com/a_thumb.jpg",
            CoverHiRes.upgrade("https://cdn.example.com/a_thumb.jpg", targetWidthPx = 180))
    }

    @Test fun srcsetPicksLargestCandidate() {
        assertEquals("https://cdn.example.com/b.jpg",
            CoverUrl.parse("https://cdn.example.com/a.jpg 400w, https://cdn.example.com/b.jpg 800w").url)
    }
}
