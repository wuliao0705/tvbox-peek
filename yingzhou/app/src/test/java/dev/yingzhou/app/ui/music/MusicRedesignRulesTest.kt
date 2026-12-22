package dev.yingzhou.app.ui.music

import org.junit.Assert.assertEquals
import org.junit.Test

// 作者：无聊
// 音乐重设计纯规则：主打卡三档、迷你条进度环分数、播放页歌词预览两行。
// 本地无 Java 工具链，未运行，随攒版打包跑全量。
class MusicRedesignRulesTest {

    @Test fun heroModePriority() {
        assertEquals(MusicHeroMode.CHART_SONG,
            musicHeroMode(hasChartSong = true, hasSheet = true))
        assertEquals(MusicHeroMode.CHART_SONG,
            musicHeroMode(hasChartSong = true, hasSheet = false))
        assertEquals(MusicHeroMode.SHEET,
            musicHeroMode(hasChartSong = false, hasSheet = true))
        assertEquals(MusicHeroMode.EMPTY,
            musicHeroMode(hasChartSong = false, hasSheet = false))
    }

    @Test fun miniBarProgressFraction() {
        // 时长未知不画环。
        assertEquals(-1f, miniBarProgressFraction(0L, 0L), 0f)
        assertEquals(-1f, miniBarProgressFraction(5_000L, -1L), 0f)
        assertEquals(0f, miniBarProgressFraction(0L, 10_000L), 0f)
        assertEquals(0.5f, miniBarProgressFraction(5_000L, 10_000L), 0f)
        assertEquals(1f, miniBarProgressFraction(10_000L, 10_000L), 0f)
        // 超界钳制，不画过头。
        assertEquals(1f, miniBarProgressFraction(12_000L, 10_000L), 0f)
        assertEquals(0f, miniBarProgressFraction(-500L, 10_000L), 0f)
    }

    @Test fun lyricPreviewLines() {
        // 默认当前行 + 下一行。
        assertEquals("当前" to "下一",
            lyricPreview("当前", "下一", "译文", showTranslation = false))
        // 开翻译且本行有翻译：第二行换翻译。
        assertEquals("当前" to "译文",
            lyricPreview("当前", "下一", "译文", showTranslation = true))
        // 开翻译但本行无翻译：回落下一行。
        assertEquals("当前" to "下一",
            lyricPreview("当前", "下一", "", showTranslation = true))
        // 无当前行（间奏/未开始）：两行按原样传，UI 显状态文案。
        assertEquals("" to "下一",
            lyricPreview("", "下一", "", showTranslation = false))
        assertEquals("" to "",
            lyricPreview("", "", "", showTranslation = true))
    }
}
