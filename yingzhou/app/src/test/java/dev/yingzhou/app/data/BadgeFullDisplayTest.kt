package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 徽章全显示（2026-12-25）：全识别、分组/单枚开关、置顶、无数据不编造。 */
class BadgeFullDisplayTest {

    @Test fun `全部规格都识别不截断`() {
        val labels = MediaBadges.detect(
            "某片 8K 4K 1080P 杜比视界 HDR10+ H.265 AV1 杜比全景声 DTS " +
                "5.1声道 中字 英字 双语 粤语 原盘 WEB-DL 完结",
            settings = BadgeSettings.DEFAULT).map { it.label }
        assertEquals(
            listOf("8K", "4K", "1080P", "杜比视界", "HDR10+", "H.265", "AV1",
                "杜比全景声", "DTS", "5.1声道", "中字", "英字", "双语", "粤语",
                "完结", "原盘", "Web"),
            labels)
    }

    @Test fun `HDR分级不重复出枚`() {
        // HDR10+ 不再叠 HDR10/HDR；杜比视界不再叠 Dolby。
        assertEquals(listOf("杜比视界", "HDR10+"),
            MediaBadges.detect("杜比视界 HDR10+",
                settings = BadgeSettings.DEFAULT).map { it.label })
        assertEquals(listOf("HDR"),
            MediaBadges.detect("HDR 高清版",
                settings = BadgeSettings.DEFAULT).map { it.label }
                .filter { it == "HDR" })
    }

    @Test fun `关分组与关单枚真隐藏`() {
        val text = "某片 4K HDR H.265 中字"
        val noCodec = BadgeSettings(disabledGroups = setOf(BadgeGroup.CODEC))
        assertEquals(listOf("4K", "HDR", "中字"),
            MediaBadges.detect(text, settings = noCodec).map { it.label })
        val noK4 = BadgeSettings(disabledKinds = setOf(BadgeKind.K4))
        assertEquals(listOf("HDR", "H.265", "中字"),
            MediaBadges.detect(text, settings = noK4).map { it.label })
        // 全关返回空，调用方按 hideWhenEmpty 隐藏整行。
        val allOff = BadgeSettings(disabledGroups = BadgeGroup.entries.toSet())
        assertTrue(MediaBadges.detect(text, settings = allOff).isEmpty())
    }

    @Test fun `置顶排最前且保置顶顺序`() {
        val settings = BadgeSettings(
            pinnedKinds = listOf(BadgeKind.ZH_SUB, BadgeKind.K4))
        assertEquals(listOf("中字", "4K", "HDR"),
            MediaBadges.detect("某片 4K HDR 中字", settings = settings)
                .map { it.label })
    }

    @Test fun `多组关只显最高优先级组`() {
        val settings = BadgeSettings(multiPack = false)
        assertEquals(listOf("4K"),
            MediaBadges.detect("某片 4K HDR 中字", settings = settings)
                .map { it.label })
    }

    @Test fun `评级按体系显示不编造`() {
        val tw = "某片 限制级 PG-13"
        assertEquals(listOf("限制级"),
            MediaBadges.detect(tw, settings = BadgeSettings.DEFAULT)
                .map { it.label })
        assertEquals(listOf("PG-13"),
            MediaBadges.detect(tw, settings = BadgeSettings(
                ratingSystem = BadgeRatingSystem.US)).map { it.label })
        assertTrue(MediaBadges.detect(tw, settings = BadgeSettings(
            ratingSystem = BadgeRatingSystem.NONE)).isEmpty())
        // 无分级文本不猜分级；普通 R 字母不误认。
        assertTrue(MediaBadges.detect("某片 R",
            settings = BadgeSettings(
                ratingSystem = BadgeRatingSystem.US)).isEmpty())
    }

    @Test fun `评分数与产地只认真实字段`() {
        assertEquals("豆瓣 8.5",
            MediaBadges.scoreBadge("douban", "8.5", BadgeSettings.DEFAULT)?.label)
        assertEquals("TMDB 7.9",
            MediaBadges.scoreBadge("tmdb", "7.9", BadgeSettings.DEFAULT)?.label)
        assertNull(MediaBadges.scoreBadge("douban", "0", BadgeSettings.DEFAULT))
        assertNull(MediaBadges.scoreBadge("tmdb", "", BadgeSettings.DEFAULT))
        assertNull(MediaBadges.scoreBadge("douban", "11", BadgeSettings.DEFAULT))
        // 评分开关关了真隐藏。
        assertNull(MediaBadges.scoreBadge("douban", "8.5",
            BadgeSettings(disabledKinds = setOf(BadgeKind.DOUBAN_SCORE))))
        assertEquals("中国大陆",
            MediaBadges.originBadge("中国大陆/香港", BadgeSettings.DEFAULT)?.label)
        assertNull(MediaBadges.originBadge("", BadgeSettings.DEFAULT))
        assertNull(MediaBadges.originBadge("未知", BadgeSettings.DEFAULT))
    }

    @Test fun `整片徽章全显豆瓣站内产地集数`() {
        val vod = Vod(
            vodName = "庆余年 4K 杜比视界 中字", vodRemarks = "更新至36集",
            vodArea = "中国大陆", vodDoubanScore = "8.5", vodScore = "8.2")
        assertEquals(
            listOf("豆瓣 8.5", "评分 8.2", "4K", "杜比视界", "中字",
                "中国大陆", "更新至36集"),
            MediaBadges.forVod(vod, BadgeSettings.DEFAULT).map { it.label })
        // 无任何真实数据不编徽章。
        assertTrue(MediaBadges.forVod(Vod(vodName = "普通片"),
            BadgeSettings.DEFAULT).isEmpty())
    }

    @Test fun `排列分行不丢枚`() {
        val badges = listOf("4K", "HDR", "H.265", "中字", "完结")
        assertEquals(listOf(badges),
            BadgeSettings(layout = BadgeLayout.SINGLE_ROW).rows(badges))
        assertEquals(listOf(badges),
            BadgeSettings(layout = BadgeLayout.CAROUSEL).rows(badges))
        assertEquals(
            listOf(listOf("4K", "HDR"), listOf("H.265", "中字"), listOf("完结")),
            BadgeSettings(layout = BadgeLayout.DOUBLE_ROW, perRow = 2)
                .rows(badges))
        assertFalse(BadgeSettings().rowVisible(emptyList()))
        assertTrue(BadgeSettings(hideWhenEmpty = false)
            .rowVisible(emptyList()))
    }

    @Test fun `多源并集同种类留一枚`() {
        val a = MediaBadges.forVod(
            Vod(vodName = "某片 4K", vodDoubanScore = "8.5"),
            BadgeSettings.DEFAULT)
        val b = MediaBadges.forVod(
            Vod(vodName = "某片 HDR 中字", vodArea = "美国"),
            BadgeSettings.DEFAULT)
        assertEquals(listOf("豆瓣 8.5", "4K", "HDR", "中字", "美国"),
            MediaBadges.union(listOf(a, b), BadgeSettings.DEFAULT)
                .map { it.label })
    }

    @Test fun `新增年份时长类型平台高帧率位深只认真实字段`() {
        val vod = Vod(
            vodName = "某片 4K 10bit 60帧 IMAX Netflix", vodRemarks = "完结",
            vodYear = "2024", vodDuration = "128分钟", vodClass = "动作/冒险",
            vodArea = "美国")
        assertEquals(
            listOf("4K", "高帧率", "10bit", "美国", "2024", "128分钟",
                "动作", "IMAX", "Netflix", "完结"),
            MediaBadges.forVod(vod, BadgeSettings.DEFAULT).map { it.label })
        // 无真实字段不编造；关单枚真隐藏。
        assertNull(MediaBadges.yearBadge("", BadgeSettings.DEFAULT))
        assertNull(MediaBadges.durationBadge("未知", BadgeSettings.DEFAULT))
        assertNull(MediaBadges.genreBadge("未知", BadgeSettings.DEFAULT))
        assertNull(MediaBadges.platformBadge("普通片",
            settings = BadgeSettings.DEFAULT))
        assertNull(MediaBadges.yearBadge("2024",
            BadgeSettings(disabledKinds = setOf(BadgeKind.YEAR))))
        assertEquals("45分钟",
            MediaBadges.durationBadge("45", BadgeSettings.DEFAULT)?.label)
        assertEquals("Disney+",
            MediaBadges.platformBadge("Disney+ 原创",
                settings = BadgeSettings.DEFAULT)?.label)
    }

    @Test fun `新增真徽章识别不误认`() {
        val labels = MediaBadges.detect(
            "某片 2K HDR Vivid MKV DTS:X DDP 泰语 内嵌字幕 未删减 导演剪辑版 3D 独家首播",
            settings = BadgeSettings.DEFAULT).map { it.label }
        assertEquals(
            listOf("2K", "HDR Vivid", "MKV", "DTS:X", "DDP", "泰语",
                "内嵌字幕", "未删减", "导演剪辑版", "3D", "独家", "首播"),
            labels)
        // DTS:X 不叠 DTS；DDP 不叠 AC3/Dolby；内嵌硬字幕只出内嵌。
        assertEquals(listOf("DTS:X"),
            MediaBadges.detect("DTS:X", settings = BadgeSettings.DEFAULT)
                .map { it.label })
        assertEquals(listOf("DDP"),
            MediaBadges.detect("杜比数字+", settings = BadgeSettings.DEFAULT)
                .map { it.label })
        assertEquals(listOf("内嵌字幕"),
            MediaBadges.detect("内嵌硬字幕", settings = BadgeSettings.DEFAULT)
                .map { it.label })
        assertEquals(listOf("标清", "枪版"),
            MediaBadges.detect("标清 枪版", settings = BadgeSettings.DEFAULT)
                .map { it.label })
        // 普通文本不猜新徽章。
        assertTrue(MediaBadges.detect("普通剧情片",
            settings = BadgeSettings.DEFAULT).isEmpty())
    }

    @Test fun `多平台徽章同时显示`() {
        val vod = Vod(vodName = "某剧", vodRemarks = "腾讯视频 Netflix 独家",
            vodPlayFrom = "优酷")
        val labels = MediaBadges.forVod(vod, BadgeSettings.DEFAULT)
            .map { it.label }
        assertTrue(labels.containsAll(listOf("优酷", "腾讯视频", "Netflix", "独家")))
        // 关平台单枚全隐藏；无平台名不编。
        assertTrue(MediaBadges.platformBadges("腾讯视频 Netflix",
            settings = BadgeSettings(disabledKinds = setOf(BadgeKind.PLATFORM)))
            .isEmpty())
        assertTrue(MediaBadges.platformBadges("某剧",
            settings = BadgeSettings.DEFAULT).isEmpty())
        // 时长时分秒格式与漫画话数。
        assertEquals("105分钟",
            MediaBadges.durationBadge("1:45:00", BadgeSettings.DEFAULT)?.label)
        assertEquals("更新至12话",
            MediaBadges.episodeBadge("更新至12话", BadgeSettings.DEFAULT)?.label)
    }
}
