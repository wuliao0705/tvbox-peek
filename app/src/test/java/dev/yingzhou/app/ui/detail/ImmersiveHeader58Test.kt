package dev.yingzhou.app.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化58 路2：沉浸头部徽章/画质/取色纯逻辑。 */
class ImmersiveHeader58Test {

    @Test fun `badges show year type episodes rating quality in fixed order`() {
        val badges = ImmersiveHeaderRules.buildBadges(
            year = "2024-05-01", typeLabel = "剧情 / 悬疑",
            episodeCount = 24, ratingLabel = "豆瓣 8.5",
            qualitySources = listOf("更新至24集 1080P"),
        )
        // 哥哥口径都显示：不折叠 +N，类型也保留，FlowRow 换行容纳。
        assertEquals(
            listOf("2024", "剧情 / 悬疑", "共 24 集", "豆瓣 8.5", "1080P"),
            badges.map { it.label })
        assertEquals(HeaderBadgeKind.BRAND, badges[3].kind)
        assertTrue(badges[3].isRating)
        assertEquals(HeaderBadgeKind.SILVER, badges[4].kind)
    }

    @Test fun `no data badges disappear instead of placeholders`() {
        assertEquals(emptyList<HeaderBadge>(), ImmersiveHeaderRules.buildBadges(
            year = "未知", typeLabel = "", episodeCount = 0,
            ratingLabel = null, qualitySources = listOf("", "高清"),
        ))
        // 单集电影不摆「共1集」。
        val movie = ImmersiveHeaderRules.buildBadges(
            year = "2023", typeLabel = "电影", episodeCount = 1,
            ratingLabel = null, qualitySources = emptyList(),
        )
        assertEquals(listOf("2023", "电影"), movie.map { it.label })
    }

    @Test fun `finished remarks become status badge`() {
        val badges = ImmersiveHeaderRules.buildBadges(
            year = "", typeLabel = "", episodeCount = 1,
            ratingLabel = null, qualitySources = emptyList(),
            remarks = "已完结",
        )
        assertEquals(listOf("已完结"), badges.map { it.label })
    }

    @Test fun `quality only from explicit tokens gold for high spec`() {
        assertEquals("4K" to HeaderBadgeKind.GOLD,
            ImmersiveHeaderRules.qualityBadge(listOf("4K高清"))?.let { it.label to it.kind })
        assertEquals("HDR" to HeaderBadgeKind.GOLD,
            ImmersiveHeaderRules.qualityBadge(listOf("HDR10+"))?.let { it.label to it.kind })
        assertEquals("Dolby Vision" to HeaderBadgeKind.GOLD,
            ImmersiveHeaderRules.qualityBadge(listOf("杜比视界"))?.let { it.label to it.kind })
        assertEquals("720P" to HeaderBadgeKind.SILVER,
            ImmersiveHeaderRules.qualityBadge(listOf("720p"))?.let { it.label to it.kind })
        // 没明写规格不猜：高清/蓝光/片名里的数字都不算画质。
        assertNull(ImmersiveHeaderRules.qualityBadge(listOf("高清", "蓝光", "第4集")))
        assertNull(ImmersiveHeaderRules.qualityBadge(emptyList()))
        // 高规格优先于低规格同现。
        assertEquals("4K",
            ImmersiveHeaderRules.qualityBadge(listOf("1080P", "4K"))?.label)
    }

    @Test fun `ambient clamp keeps hue but stays dark`() {
        fun channels(argb: Int) = Triple(
            (argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF)
        // 艳红海报：压色度+压亮度后仍偏红、最亮通道进暗场区间。
        val red = channels(ImmersiveHeaderRules.ambientArgb(0xFFFF2020.toInt()))
        assertTrue(red.first > red.second && red.first > red.third)
        assertTrue(red.first in 42..78)
        // 近黑主色：抬到可辨色相但仍暗，不整页发亮。
        val dark = channels(ImmersiveHeaderRules.ambientArgb(0xFF0A1428.toInt()))
        assertTrue(maxOf(dark.first, dark.second, dark.third) in 42..78)
        assertTrue(dark.third > dark.first)
        // 纯黑退中性暗底。
        assertEquals(0xFF10141A.toInt(),
            ImmersiveHeaderRules.ambientArgb(0xFF000000.toInt()))
    }

    @Test fun `hash fallback stable per title and dark`() {
        val a = ImmersiveHeaderRules.hashAmbientArgb("某部剧")
        assertEquals(a, ImmersiveHeaderRules.hashAmbientArgb("某部剧"))
        assertEquals(0xFF0B0E13.toInt(), ImmersiveHeaderRules.hashAmbientArgb(""))
        val maxChannel = maxOf(
            (a ushr 16) and 0xFF, (a ushr 8) and 0xFF, a and 0xFF)
        assertTrue(maxChannel <= 0x40)
        // 不同片名允许同色相族，但哈希不是恒定一色。
        val colors = (1..20).map {
            ImmersiveHeaderRules.hashAmbientArgb("片名$it") }.toSet()
        assertNotEquals(1, colors.size)
    }

    @Test fun `overview collapse only for long text`() {
        assertTrue(!ImmersiveHeaderRules.overviewCollapseVisible("短简介"))
        assertTrue(ImmersiveHeaderRules.overviewCollapseVisible("长".repeat(200)))
        // 超过约一行就给展开钮静态读，不只剩跑马灯。
        assertTrue(ImmersiveHeaderRules.overviewCollapseVisible("长".repeat(60)))
    }
}
