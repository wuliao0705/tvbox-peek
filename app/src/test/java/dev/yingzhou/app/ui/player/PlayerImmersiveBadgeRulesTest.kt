package dev.yingzhou.app.ui.player

import dev.yingzhou.app.recommendation.RatingInfo
import dev.yingzhou.app.ui.player.PlayerFormRules.PlayerForm
import dev.yingzhou.app.ui.player.PlayerImmersiveBadgeRules.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化59 路C：横屏全屏沉浸徽章行（豆瓣/TMDB/4K/线路）纯规则。 */
class PlayerImmersiveBadgeRulesTest {

    private fun labels(
        ratings: List<RatingInfo> = emptyList(),
        showExternal: Boolean = true,
        qualitySources: List<String> = emptyList(),
        videoWidth: Int = 0,
        videoHeight: Int = 0,
        lineName: String = "",
    ) = PlayerImmersiveBadgeRules.build(
        ratings, showExternal, qualitySources, videoWidth, videoHeight, lineName)

    @Test fun `badge row only in landscape fullscreen`() {
        assertTrue(PlayerImmersiveBadgeRules.visibleIn(PlayerForm.LANDSCAPE_FULLSCREEN))
        for (form in PlayerForm.entries - PlayerForm.LANDSCAPE_FULLSCREEN) {
            assertFalse(form.name, PlayerImmersiveBadgeRules.visibleIn(form))
        }
    }

    @Test fun `preview order douban tmdb quality codec line`() {
        val badges = labels(
            ratings = listOf(
                RatingInfo("TMDB", 8.4, 900),
                RatingInfo("豆瓣", 8.7, 124_000),
                RatingInfo("站点", 9.9, 3),
            ),
            qualitySources = listOf("更新至12集", "线路一·4K 杜比视界 HEVC", "第3集"),
            lineName = "线路一·4K",
        )
        // 评分都显示：站点分也上行（标来源），不再只留两枚。
        assertEquals(
            listOf("豆瓣 8.7", "TMDB 8.4", "站点 9.9", "4K 杜比视界", "HEVC", "线路一"),
            badges.map { it.label })
        assertEquals(
            listOf(Kind.RATING, Kind.RATING, Kind.RATING, Kind.QUALITY, Kind.CODEC, Kind.LINE),
            badges.map { it.kind })
    }

    @Test fun `no data no badges no empty shell`() {
        assertTrue(labels().isEmpty())
        // 无评分/无规格/无线索名整行消失，不摆「暂无」占位。
        assertTrue(labels(qualitySources = listOf("", "更新至12集")).isEmpty())
    }

    @Test fun `external ratings gated for skipped categories`() {
        val ratings = listOf(
            RatingInfo("豆瓣", 8.7), RatingInfo("TMDB", 8.4), RatingInfo("站点", 7.5))
        assertEquals(listOf("站点 7.5"),
            labels(ratings = ratings, showExternal = false).map { it.label })
        assertEquals(listOf("豆瓣 8.7", "TMDB 8.4", "站点 7.5"),
            labels(ratings = ratings, showExternal = true).map { it.label })
    }

    @Test fun `invalid and duplicate ratings filtered`() {
        val badges = labels(ratings = listOf(
            RatingInfo("豆瓣", 0.0), RatingInfo("TMDB", 11.0),
            RatingInfo("豆瓣", 8.7, 10), RatingInfo("豆瓣", 8.9, 99),
            RatingInfo("", 9.0), RatingInfo("站点", Double.NaN),
        ))
        // 同源留人数多的一条；无效分整枚消失。
        assertEquals(listOf("豆瓣 8.9"), badges.map { it.label })
    }

    @Test fun `real resolution wins over advertised quality`() {
        // 线路名吹 4K、实际只出 1080：只摆真实 1080P。
        assertEquals(listOf("1080P", "线路一"),
            labels(qualitySources = listOf("线路一·4K"),
                videoWidth = 1920, videoHeight = 1080,
                lineName = "线路一·4K").map { it.label })
        // 真 4K 出画摆 4K；低于 720 不摆画质徽章。
        assertEquals(listOf("4K"),
            labels(videoWidth = 3840, videoHeight = 2160).map { it.label })
        assertTrue(labels(qualitySources = listOf("4K"),
            videoWidth = 854, videoHeight = 480).isEmpty())
        // 未出画才退回文本 token。
        assertEquals(listOf("1080P"),
            labels(qualitySources = listOf("线路二 · 1080P")).map { it.label })
    }

    @Test fun `dolby and hdr merge with tier codec only when written`() {
        assertEquals(listOf("杜比视界"),
            labels(qualitySources = listOf("杜比视界")).map { it.label })
        assertEquals(listOf("1080P HDR"),
            labels(qualitySources = listOf("HDR"),
                videoWidth = 1920, videoHeight = 1080).map { it.label })
        // 编码不猜：没明写 HEVC/AV1 就没有编码徽章。
        assertEquals(listOf("4K"),
            labels(qualitySources = listOf("4K 高清")).map { it.label })
        assertEquals(listOf("AV1"),
            labels(qualitySources = listOf("AV1")).map { it.label })
    }

    @Test fun `line label dedupes quality and truncates`() {
        // 线路名本身只是规格词且已有画质徽章：不重复摆。
        assertEquals(listOf("4K"),
            labels(qualitySources = listOf("4K"), lineName = "4K").map { it.label })
        // 无画质徽章时线路名原样保留（含规格尾巴，真实字段）。
        assertEquals(listOf("线路一·4K"),
            labels(lineName = "线路一·4K").map { it.label })
        val long = labels(lineName = "这是一条名字特别特别长的备用线路名称啊").single()
        assertEquals(Kind.LINE, long.kind)
        assertTrue(long.label.endsWith("…"))
        assertEquals(PlayerImmersiveBadgeRules.LINE_LABEL_MAX_CHARS + 1, long.label.length)
    }
}
