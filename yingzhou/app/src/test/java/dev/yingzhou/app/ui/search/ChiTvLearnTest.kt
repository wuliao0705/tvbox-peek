package dev.yingzhou.app.ui.search
import dev.yingzhou.app.recommendation.DiscoverRepository
import org.junit.Assert.assertEquals
import org.junit.Test
class ChiTvLearnTest {
    @Test fun remarksNormalized() {
        assertEquals("更新至12集", normalizeSearchRemarks("更新至第12集"))
        assertEquals("全24集", normalizeSearchRemarks("全24集完结"))
        assertEquals("已完结", normalizeSearchRemarks("已完结"))
        assertEquals("HD", normalizeSearchRemarks("HD"))
    }
    @Test fun bangumiCoverViaWeserv() {
        assertEquals("https://images.weserv.nl/?url=ssl:lain.bgm.tv/pic/cover/l/x.jpg",
            DiscoverRepository.weservBangumiCover("https://lain.bgm.tv/pic/cover/l/x.jpg"))
        assertEquals("https://example.com/a.jpg", DiscoverRepository.weservBangumiCover("https://example.com/a.jpg"))
    }
}
