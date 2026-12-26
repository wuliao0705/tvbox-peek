package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.recommendation.CommentInfo
import dev.yingzhou.app.recommendation.RatingInfo
import dev.yingzhou.app.recommendation.ReviewInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 施工59 路A：详情定版顺序/无数据降级/徽章行纯逻辑。 */
class DetailSectionOrderRulesTest {

    private fun visible(
        hasCast: Boolean = true,
        externalAllowed: Boolean = true,
        stills: Int = 3,
        trailers: Int = 2,
        related: Int = 6,
        comments: Int = 8,
    ) = DetailSectionOrderRules.visibleSections(
        hasCast = hasCast,
        externalAllowed = externalAllowed,
        stillCount = stills,
        trailerCount = trailers,
        relatedCount = related,
        commentCount = comments,
    )

    @Test fun `canonical order is episodes cast stills trailers related comments`() {
        assertEquals(
            listOf(
                DetailSection.EPISODES, DetailSection.CAST,
                DetailSection.STILLS, DetailSection.TRAILERS,
                DetailSection.RELATED, DetailSection.COMMENTS,
            ),
            visible())
        assertEquals(
            DetailSectionOrderRules.CANONICAL_ORDER, visible())
    }

    @Test fun `missing data hides whole section and keeps relative order`() {
        // 无剧照无推荐：其余段不乱序、不留空壳。
        assertEquals(
            listOf(
                DetailSection.EPISODES, DetailSection.CAST,
                DetailSection.TRAILERS, DetailSection.COMMENTS,
            ),
            visible(stills = 0, related = 0))
        // 无演职员无预告无评论。
        assertEquals(
            listOf(
                DetailSection.EPISODES, DetailSection.STILLS,
                DetailSection.RELATED,
            ),
            visible(hasCast = false, trailers = 0, comments = 0))
    }

    @Test fun `no external data at all leaves episodes and site cast only`() {
        assertEquals(
            listOf(DetailSection.EPISODES, DetailSection.CAST),
            visible(stills = 0, trailers = 0, related = 0, comments = 0))
        // 连站源演职员都没有：只剩选集首位（无线路时为空态占位）。
        assertEquals(
            listOf(DetailSection.EPISODES),
            visible(
                hasCast = false, stills = 0, trailers = 0,
                related = 0, comments = 0))
    }

    @Test fun `skip category hides external four but keeps episodes and cast`() {
        // 短剧/直播/音乐：外部数据即使误带也不铺，站源真实段照显。
        assertEquals(
            listOf(DetailSection.EPISODES, DetailSection.CAST),
            visible(externalAllowed = false))
    }

    @Test fun `badges platform colors tmdb douban spec glass status blue`() {
        val badges = DetailBadgeRules.build(
            ratings = listOf(
                RatingInfo("TMDB", 8.4, 1200),
                RatingInfo("豆瓣", 8.7, 124000),
            ),
            qualitySources = listOf("更新至12集 4K 杜比视界"),
            remarks = "更新至12集",
            externalAllowed = true,
        )
        assertEquals(
            listOf(
                "TMDB 8.4" to HeaderBadgeKind.PLATFORM_TMDB,
                "豆瓣 8.7" to HeaderBadgeKind.PLATFORM_DOUBAN,
                "4K" to HeaderBadgeKind.GLASS,
                "杜比视界" to HeaderBadgeKind.GLASS,
                "连载中 · 更新至12集" to HeaderBadgeKind.STATUS_BLUE,
            ),
            badges.map { it.label to it.kind })
        assertEquals(listOf(true, true, false, false, false),
            badges.map { it.isRating })
    }

    @Test fun `badges hide invalid ratings and never invent spec or status`() {
        // 无效分/没明写规格/备注为空：整行消失，不摆占位。
        assertEquals(
            emptyList<HeaderBadge>(),
            DetailBadgeRules.build(
                ratings = listOf(
                    RatingInfo("豆瓣", 0.0), RatingInfo("TMDB", 11.0)),
                qualitySources = listOf("高清", "蓝光"),
                remarks = "",
                externalAllowed = true,
            ))
        // 跳过类目藏评分，但站源规格/状态照显。
        val shortDrama = DetailBadgeRules.build(
            ratings = listOf(RatingInfo("豆瓣", 8.7)),
            qualitySources = listOf("1080P"),
            remarks = "更新至30集",
            externalAllowed = false,
        )
        assertEquals(
            listOf("1080P", "连载中 · 更新至30集"),
            shortDrama.map { it.label })
        // 只有站点分时玻璃徽章标明来源，不冒充豆瓣/TMDB。
        val siteOnly = DetailBadgeRules.build(
            ratings = listOf(RatingInfo("站点", 7.5)),
            qualitySources = emptyList(), remarks = "",
            externalAllowed = true,
        )
        assertEquals(
            listOf("站点 7.5" to HeaderBadgeKind.GLASS),
            siteOnly.map { it.label to it.kind })
    }

    @Test fun `spec label only explicit tokens highest resolution first`() {
        assertEquals("4K 杜比视界 HEVC",
            DetailBadgeRules.specLabel(listOf("1080P", "4K DV 杜比视界 HEVC")))
        assertEquals("1080P HDR",
            DetailBadgeRules.specLabel(listOf("1080p HDR10+")))
        assertEquals("720P", DetailBadgeRules.specLabel(listOf("720p")))
        assertNull(DetailBadgeRules.specLabel(listOf("高清", "第4集")))
        assertNull(DetailBadgeRules.specLabel(emptyList()))
    }

    @Test fun `status label only from explicit remarks`() {
        assertEquals("连载中 · 更新至12集",
            DetailBadgeRules.statusLabel("更新至12集"))
        assertEquals("已完结 · 全40集",
            DetailBadgeRules.statusLabel("全40集完结"))
        assertEquals("已完结", DetailBadgeRules.statusLabel("已完结"))
        assertEquals("独家", DetailBadgeRules.statusLabel("独家"))
        // 纯规格备注不重复上状态徽章；长备注不塞徽章；空不编连载中。
        assertNull(DetailBadgeRules.statusLabel("4K"))
        assertNull(DetailBadgeRules.statusLabel("这是一段很长的备注文字说明"))
        assertNull(DetailBadgeRules.statusLabel(""))
        assertNull(DetailBadgeRules.statusLabel("未知"))
    }

    @Test fun `douban comments resolved empty keeps section with reason`() {
        // 补齐完成无评论：末段保留明说，不整段消失。
        val v = DetailSectionOrderRules.visibleSections(
            hasCast = true, externalAllowed = true, stillCount = 0,
            trailerCount = 0, relatedCount = 0, commentCount = 0,
            commentsResolved = true)
        assertTrue(DetailSection.COMMENTS in v)
        assertTrue(DoubanCommentRules.emptyHint("", true).contains("加载中"))
        assertTrue(DoubanCommentRules.emptyHint("123", false).contains("已匹配"))
        assertTrue(DoubanCommentRules.emptyHint("", false).contains("未匹配"))
    }

    @Test fun `douban comment sort distribution relative time`() {
        val comments = listOf(
            CommentInfo("甲", stars = 5, text = "a", time = "2026-12-20 10:00", votes = 3),
            CommentInfo("乙", stars = 4, text = "b", time = "2026-12-25 10:00", votes = 9),
            CommentInfo("丙", stars = 5, text = "c", time = "2026-12-24 10:00", votes = 9),
        )
        assertEquals(listOf("乙", "丙", "甲"),
            DoubanCommentRules.sortComments(comments, 1).map { it.author })
        assertEquals(listOf("乙", "丙", "甲"),
            DoubanCommentRules.sortComments(comments, 2).map { it.author })
        assertEquals(comments, DoubanCommentRules.sortComments(comments, 0))
        val reviews = listOf(
            ReviewInfo("旧", "甲", time = "2026-01-01", votes = 50),
            ReviewInfo("新", "乙", time = "2026-12-01", votes = 1),
        )
        assertEquals("旧", DoubanCommentRules.sortReviews(reviews, 0).first().title)
        assertEquals("新", DoubanCommentRules.sortReviews(reviews, 1).first().title)
        // 真分布优先；无真分布退样本并标 false。
        val (real, isReal) = DoubanCommentRules.distributionPercents(
            RatingInfo("豆瓣", 6.5, 100, listOf(10.0, 20.0, 30.0, 25.0, 15.0)), comments)
        assertTrue(isReal); assertEquals(30.0, real[2], 0.001)
        val (sample, sampleReal) = DoubanCommentRules.distributionPercents(null, comments)
        assertTrue(!sampleReal)
        assertEquals(200.0 / 3, sample[0], 0.001)
        assertTrue(DoubanCommentRules.distributionPercents(null, emptyList()).first.isEmpty())
        assertEquals("今天", DoubanCommentRules.relativeTime("2026-12-26 09:00", "2026-12-26"))
        assertEquals("昨天", DoubanCommentRules.relativeTime("2026-12-25", "2026-12-26"))
        assertEquals("6天前", DoubanCommentRules.relativeTime("2026-12-20", "2026-12-26"))
        assertEquals("2个月前", DoubanCommentRules.relativeTime("2026-10-26", "2026-12-26"))
        assertEquals("1年前", DoubanCommentRules.relativeTime("2025-12-26", "2026-12-26"))
        assertEquals("", DoubanCommentRules.relativeTime("", "2026-12-26"))
    }
}
