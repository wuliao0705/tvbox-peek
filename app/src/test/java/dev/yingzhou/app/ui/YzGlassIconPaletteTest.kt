package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 彩色液态玻璃图标块色板：确定性、区分度、色相带合法。 */
class YzGlassIconPaletteTest {

    @Test
    fun sameSeedSameColorAcrossCalls() {
        assertEquals(
            YzGlassIconPalette.huePair("配置管理"),
            YzGlassIconPalette.huePair("配置管理"))
        assertEquals(
            YzGlassIconPalette.huePair(" Player "),
            YzGlassIconPalette.huePair("player"))
    }

    @Test
    fun settingsEntriesGetVariedColors() {
        val seeds = listOf(
            "配置管理", "播放源", "TMDB 增强", "弹幕", "主题个性化",
            "徽章", "插件仓库", "快捷导入", "缓存", "无痕模式",
            "备份与恢复", "应用更新", "调试日志", "py 书架",
        )
        val hues = seeds.map { YzGlassIconPalette.huePair(it).startHue }.toSet()
        // 不要求全不同（10 色相带），但不能全挤一个色。
        assertTrue("distinct hues=$hues", hues.size >= 5)
    }

    @Test
    fun huePairIsAdjacentGradient() {
        for (seed in listOf("", "a", "书架", "interfaces", "🎬")) {
            val pair = YzGlassIconPalette.huePair(seed)
            assertTrue(pair.startHue in 0f..360f)
            assertEquals(28f, pair.endHue - pair.startHue, 0.001f)
        }
    }
}
