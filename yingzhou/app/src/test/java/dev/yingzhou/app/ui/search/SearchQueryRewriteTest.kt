package dev.yingzhou.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryRewriteTest {

    @Test fun stripsSeasonYearEdition() {
        val candidates = SearchQueryRewrite.candidates("庆余年第二季")
        assertEquals("庆余年", candidates.first().keyword)
        assertTrue(SearchQueryRewrite.candidates("某片 (2024)")
            .any { it.keyword == "某片" })
        assertTrue(SearchQueryRewrite.candidates("某片剧场版")
            .any { it.keyword == "某片" })
    }

    @Test fun traditionalToSimplifiedAndHeadTitle() {
        assertTrue(SearchQueryRewrite.candidates("愛情公寓")
            .any { it.keyword == "爱情公寓" })
        assertTrue(SearchQueryRewrite.candidates("庆余年：外传篇")
            .any { it.keyword == "庆余年" })
    }

    @Test fun guards() {
        assertTrue(SearchQueryRewrite.candidates("庆").isEmpty())
        assertTrue(SearchQueryRewrite.candidates("庆余年")
            .none { it.keyword == "庆余年" })
        assertTrue(SearchQueryRewrite.candidates("庆余年第二季 (2024) 剧场版")
            .size <= SearchQueryRewrite.MAX_CANDIDATES)
        assertTrue(SearchQueryRewrite.notice(
            "庆余年第二季", SearchQueryRewrite.Candidate("庆余年", "去掉季/年份等尾注"),
        ).contains("已去掉季/年份等尾注按「庆余年」"))
    }
}
