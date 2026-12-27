package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.recommendation.RatingInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 徽章都显示（2026-12-25）：识别到的逐枚上行，无数据不编。 */
class BadgeTokenRulesTest {

    @Test fun `all explicit spec tokens become badges`() {
        assertEquals(
            listOf("4K", "杜比视界", "HDR", "HEVC", "60帧", "杜比全景声",
                "E-AC3", "5.1", "中英双字", "PG-13"),
            BadgeTokenRules.specLabels(listOf(
                "4K 杜比视界 HDR10+ HEVC 60帧 杜比全景声 E-AC3 5.1 中英双字 PG-13")))
        assertEquals(
            listOf("1080P", "AVC", "AAC", "中字", "18+"),
            BadgeTokenRules.specLabels(listOf("1080p H.264 AAC 中文字幕 18+")))
        assertEquals(
            listOf("720P", "AV1", "Opus", "TV-MA"),
            BadgeTokenRules.specLabels(listOf("720p AV1 Opus TV-MA")))
    }

    @Test fun `no explicit token no badge`() {
        assertTrue(BadgeTokenRules.specLabels(
            listOf("高清", "蓝光", "第4集", "更新至12集")).isEmpty())
        // 明确无字幕不摆字幕徽章。
        assertNull(BadgeTokenRules.subtitleLabel("无字幕"))
        assertNull(BadgeTokenRules.subtitleLabel("无中字"))
        assertEquals("中字", BadgeTokenRules.subtitleLabel("国语中字"))
        assertNull(BadgeTokenRules.ageRatingLabel("剧情 家庭"))
    }

    @Test fun `spec labels include every named platform`() {
        // 详情/播放规格行多平台：明写几个显几个，与 forVod 同口径。
        assertEquals(
            listOf("1080P", "优酷", "腾讯视频", "Netflix"),
            BadgeTokenRules.specLabels(listOf("1080P 优酷 腾讯视频 Netflix")))
        assertTrue(BadgeTokenRules.specLabels(listOf("普通剧情片")).isEmpty())
    }

    @Test fun `area badge only real area`() {
        assertEquals("中国大陆", BadgeTokenRules.areaLabel("中国大陆"))
        assertNull(BadgeTokenRules.areaLabel(""))
        assertNull(BadgeTokenRules.areaLabel("未知"))
        assertNull(BadgeTokenRules.areaLabel("这是一个特别特别长的产地说明文字"))
    }

    @Test fun `detail badges show every rating area and spec`() {
        val badges = DetailBadgeRules.build(
            ratings = listOf(
                RatingInfo("站点", 7.5), RatingInfo("TMDB", 8.4),
                RatingInfo("豆瓣", 8.7)),
            qualitySources = listOf("1080P HEVC AAC 中字"),
            remarks = "全40集完结",
            externalAllowed = true,
            area = "中国大陆",
        )
        assertEquals(
            listOf("TMDB 8.4", "豆瓣 8.7", "站点 7.5", "中国大陆",
                "1080P", "HEVC", "AAC", "中字", "已完结 · 全40集"),
            badges.map { it.label })
    }

    @Test fun `overview badges show every rating and spec without folding`() {
        val badges = ImmersiveHeaderRules.buildBadges(
            year = "2026", typeLabel = "剧情", episodeCount = 40,
            ratingLabel = null,
            ratingLabels = listOf("豆瓣 7.6", "TMDB 7.6"),
            area = "中国大陆",
            qualitySources = listOf("4K HDR HEVC 杜比全景声 中字"),
            remarks = "更新至12集",
        )
        assertEquals(
            listOf("2026", "剧情", "中国大陆", "共 40 集",
                "豆瓣 7.6", "TMDB 7.6", "4K", "HDR", "HEVC", "杜比全景声", "中字"),
            badges.map { it.label })
    }
}
