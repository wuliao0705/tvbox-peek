package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.RatingInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 豆瓣/TMDB 详情布局纯逻辑单测：双评分不混淆、元信息清洗、
 * 演职全员保留可点（含无 personId）、导演并入。
 * 注意：交付环境无 JDK，这些用例未实际执行，云端构建时跑。
 */
class DetailLayoutRulesTest {

    @Test
    fun `双评分各自成徽章且过滤无效与同源重复`() {
        val badges = detailRatingBadges(
            listOf(
                RatingInfo("豆瓣", 8.7, 123_456),
                RatingInfo("TMDB", 8.1, 9_876),
                RatingInfo("豆瓣", 8.7, 100), // 同源重复：保留人数多的一条
                RatingInfo("站点", 0.0, 10), // 无效分过滤
                RatingInfo("站点", 11.0, 10), // 超 10 过滤
                RatingInfo("站点", Double.NaN, 10),
                RatingInfo("", 7.5, -3), // 无来源标注为「评分」，人数钳到 0
            ),
        )
        assertEquals(listOf("豆瓣", "TMDB", "评分"), badges.map { it.source })
        assertEquals(123_456, badges[0].count)
        assertEquals(0, badges[2].count)
        assertTrue(isValidDetailRating(10.0))
        assertFalse(isValidDetailRating(0.0))
        assertFalse(isValidDetailRating(Double.NaN))
    }

    @Test
    fun `评分人数文案`() {
        assertEquals("12.3万人评", detailRatingCountLabel(123_456))
        assertEquals("9876 人评", detailRatingCountLabel(9_876))
        assertEquals("", detailRatingCountLabel(0))
        assertEquals("8.7", detailRatingText(8.74))
    }

    @Test
    fun `元信息清洗占位并归一年份时长`() {
        assertEquals(
            "2024 · 中国大陆 · 剧情 / 犯罪 · 2 小时 6 分钟 · 国语",
            detailMetaLine(
                "2024-03-01", "中国大陆", listOf("剧情", "犯罪", "剧情", "未知"),
                "126分钟", "国语",
            ),
        )
        assertEquals("", detailMetaLine("0000", "未知", listOf("null"), "0", "暂无"))
        assertEquals("2023", detailYearLabel("2023年"))
        assertEquals("", detailYearLabel("0000-00-00"))
        assertEquals("45 分钟", detailDurationLabel("45min"))
        assertEquals("1 小时", detailDurationLabel("60 分"))
        assertEquals("每集45分钟", detailDurationLabel("每集45分钟")) // 无把握不改写
    }

    @Test
    fun `演职清洗合并且无id演员全保留`() {
        val people = cleanDetailCast(
            listOf(
                CastMember(" 张三 ", "主演", "", personId = 42),
                CastMember("张三", "配音", "p.jpg", personId = 42), // 同 id 合并角色+补照片
                CastMember("李四", "饰 王五"), // 豆瓣演员无 id：保留，可点进人物页
                CastMember("李四", "饰 赵六"), // 同名不同角色不误并
                CastMember("未知", "主演"),
                CastMember("null", ""),
                CastMember("", "主演"),
            ),
        )
        assertEquals(3, people.size)
        assertEquals("主演 / 配音", people[0].role)
        assertEquals("p.jpg", people[0].photo)
        assertEquals(42, people[0].personId)
        assertEquals(listOf("饰 王五", "饰 赵六"), people.drop(1).map { it.role })
        assertTrue(people.drop(1).all { it.personId == 0 })
    }

    @Test
    fun `导演并入演职且不与演员重复`() {
        val people = castWithDirectors(
            listOf(CastMember("张三", "主演")),
            listOf("王导", "张三", "王导", " "),
        )
        assertEquals(listOf("王导", "张三"), people.map { it.name })
        assertEquals("导演", people[0].role)
    }

    @Test
    fun `相关推荐评分来源标注`() {
        assertEquals("TMDB", detailProviderLabel("tmdb"))
        assertEquals("豆瓣", detailProviderLabel("Douban"))
        assertEquals("", detailProviderLabel("netflix")) // 未知来源不编造
        assertEquals("", detailProviderLabel(""))
    }

    @Test
    fun `简介清洗HTML与实体`() {
        assertEquals(
            "第一行\n第二行 & 更多…",
            plainOverview("<p>第一行</p>第二行 &amp; 更多&hellip;"),
        )
        // 字面量 \n 解码为真换行，不再原样显示。
        assertEquals("第一段\n第二段", plainOverview("第一段\\n第二段"))
    }

    @Test
    fun `头图亮度自适应只看顶部且亮图才切深图标`() {
        val white = 0xFFFFFFFF.toInt()
        val black = 0xFF000000.toInt()
        // 顶部亮、下部暗：按顶部判亮（图标在顶部行）。
        val topLight = IntArray(16) { if (it < 4) white else black }
        assertTrue(DetailHeaderLuminance.isLight(
            DetailHeaderLuminance.averageTop(topLight, 4, 4)))
        // 顶部暗、下部亮：仍判暗，保持白图标。
        val topDark = IntArray(16) { if (it < 4) black else white }
        assertFalse(DetailHeaderLuminance.isLight(
            DetailHeaderLuminance.averageTop(topDark, 4, 4)))
        // 空/透明像素兜底为暗（原行为），不误切。
        assertEquals(0.0, DetailHeaderLuminance.averageTop(IntArray(0), 0, 0), 0.0)
        assertFalse(DetailHeaderLuminance.isLight(
            DetailHeaderLuminance.averageTop(IntArray(4), 2, 2)))
    }
}
