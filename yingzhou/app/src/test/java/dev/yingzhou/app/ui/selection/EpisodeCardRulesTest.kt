package dev.yingzhou.app.ui.selection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化58 路3：选集剧照卡四级降级/氛围哈希/续播进度纯规则。 */
class EpisodeCardRulesTest {

    @Test fun `still wins over frame and poster`() {
        val art = EpisodeCardRules.resolveArt(
            stillUrl = "https://img/still.jpg",
            frameUrl = "https://img/frame.jpg",
            posterUrl = "https://img/poster.jpg",
            posterShared = false)
        assertEquals(EpisodeCardRules.ArtLevel.STILL, art.level)
        assertEquals("https://img/still.jpg", art.url)
    }

    @Test fun `real frame beats poster ambient`() {
        // 帧是本集真图，海报不是：真图优先于氛围图。
        val art = EpisodeCardRules.resolveArt(
            stillUrl = "", frameUrl = "https://img/frame.jpg",
            posterUrl = "https://img/poster.jpg", posterShared = false)
        assertEquals(EpisodeCardRules.ArtLevel.FRAME, art.level)
    }

    @Test fun `poster ambient only when not shared`() {
        val single = EpisodeCardRules.resolveArt(
            stillUrl = "", frameUrl = "",
            posterUrl = "https://img/poster.jpg", posterShared = false)
        assertEquals(EpisodeCardRules.ArtLevel.POSTER, single.level)
        // 多集共享同一张 backdrop/海报：跳过海报级，不复制冒充剧照。
        val shared = EpisodeCardRules.resolveArt(
            stillUrl = "  ", frameUrl = "",
            posterUrl = "https://img/backdrop.jpg", posterShared = true)
        assertEquals(EpisodeCardRules.ArtLevel.NUMBER, shared.level)
        assertEquals("", shared.url)
    }

    @Test fun `no art falls to number ambient`() {
        val art = EpisodeCardRules.resolveArt("", "", "", posterShared = true)
        assertEquals(EpisodeCardRules.ArtLevel.NUMBER, art.level)
    }

    @Test fun `ambient family stable per title and neutral without title`() {
        assertEquals(-1, EpisodeCardRules.ambientFamily(""))
        assertEquals(-1, EpisodeCardRules.ambientFamily("  "))
        val family = EpisodeCardRules.ambientFamily("某部剧")
        assertTrue(family in 0..3)
        // 同片恒定（含大小写/空白规范化），不随机换色。
        assertEquals(family, EpisodeCardRules.ambientFamily(" 某部剧 "))
        assertEquals(
            EpisodeCardRules.ambientFamily("Title"),
            EpisodeCardRules.ambientFamily("title"))
    }

    @Test fun `card width and grid columns`() {
        // 紧凑小卡（哥哥真机判大黑卡后收小）
        assertEquals(164, EpisodeCardRules.cardWidthDp(390))
        assertEquals(208, EpisodeCardRules.cardWidthDp(700))
        assertEquals(240, EpisodeCardRules.cardWidthDp(1200))
        assertEquals(2, EpisodeCardRules.gridColumns(320f))
        assertEquals(2, EpisodeCardRules.gridColumns(390f))
        assertEquals(4, EpisodeCardRules.gridColumns(700f))
        assertEquals(2, EpisodeCardRules.gridColumns(0f))
    }

    @Test fun `progress only real fraction`() {
        assertEquals(0.5f, EpisodeCardRules.progressOrNull(0.5f)!!, 0.001f)
        assertNull(EpisodeCardRules.progressOrNull(null))
        assertNull(EpisodeCardRules.progressOrNull(0f))
        assertNull(EpisodeCardRules.progressOrNull(1f))
        assertNull(EpisodeCardRules.progressOrNull(1.5f))
        assertNull(EpisodeCardRules.progressOrNull(Float.NaN))
    }

    @Test fun `episode code pads but never truncates`() {
        assertEquals("E01", EpisodeCardRules.episodeCode(1))
        assertEquals("E09", EpisodeCardRules.episodeCode(9))
        assertEquals("E99", EpisodeCardRules.episodeCode(99))
        assertEquals("E100", EpisodeCardRules.episodeCode(100))
        assertEquals("E1234", EpisodeCardRules.episodeCode(1234))
    }

    @Test fun `compact spec caps episode code and page title`() {
        // 集号 16、页标题 17（titleLarge 档）、宫格格宽 84 小卡不压脸。
        assertEquals(16, SelectionPresentation.EPISODE_CODE_SP)
        assertEquals(17, SelectionPresentation.PAGE_TITLE_SP)
        assertEquals(84f, SelectionPresentation.GRID_CELL_DP, 0.001f)
        // 章节目录固定三列等高，顶部工具预算收紧。
        assertEquals(3, SelectionPresentation.CHAPTER_GRID_COLUMNS)
        assertEquals(76f, SelectionPresentation.CELL_HEIGHT_DP, 0.001f)
        assertEquals(118f, SelectionPresentation.toolsBudget(1000f), 0.001f)
    }
}
