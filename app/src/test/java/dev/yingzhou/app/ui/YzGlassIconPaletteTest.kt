package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 彩色渐变图标块配色表：每功能固定配色、语义归位、八键不撞色。 */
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
            "配置管理", "播放内核", "TMDB 增强", "弹幕", "主题个性化",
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

    @Test
    fun homeEightKeysHaveFixedDistinctColors() {
        val kinds = listOf(
            YzIconKind.SEARCH, YzIconKind.FILTER, YzIconKind.HISTORY,
            YzIconKind.FAVORITES, YzIconKind.REFRESH, YzIconKind.INTERFACE,
            YzIconKind.PUSH, YzIconKind.PY_SHELF,
        )
        // 八键起始色相两两至少差 18°，横滑一排一眼分得开。
        for (i in kinds.indices) for (j in i + 1 until kinds.size) {
            val diff = kotlin.math.abs(kinds[i].startHue - kinds[j].startHue)
            val circular = minOf(diff, 360f - diff)
            assertTrue("${kinds[i]} vs ${kinds[j]} diff=$circular", circular >= 18f)
        }
        // seed=中文标签/glyph 都归位到同一固定配色，不靠哈希。
        assertEquals(YzIconKind.SEARCH, YzGlassIconPalette.kindOf("搜索"))
        assertEquals(YzIconKind.FILTER, YzGlassIconPalette.kindOf("funnel"))
        assertEquals(YzIconKind.HISTORY, YzGlassIconPalette.kindOf("观看历史"))
        assertEquals(YzIconKind.FAVORITES, YzGlassIconPalette.kindOf("heart-filled"))
        assertEquals(YzIconKind.PY_SHELF, YzGlassIconPalette.kindOf("py-shelf-novel"))
        assertEquals(
            YzIconKind.SEARCH.startHue,
            YzGlassIconPalette.huePair("搜索").startHue, 0.001f)
    }

    @Test
    fun settingsAndPlayerEntriesMapToSemanticKinds() {
        val expected = mapOf(
            "配置管理" to YzIconKind.INTERFACE,
            "播放内核" to YzIconKind.PLAYBACK, "播放源" to YzIconKind.PLAYBACK,
            "TMDB 增强" to YzIconKind.TMDB,
            "弹幕" to YzIconKind.DANMAKU,
            "主题个性化" to YzIconKind.THEME,
            "徽章" to YzIconKind.BADGE,
            "分类" to YzIconKind.CATEGORY,
            "缓存" to YzIconKind.CACHE,
            "无痕模式" to YzIconKind.INCOGNITO,
            "备份与恢复" to YzIconKind.BACKUP,
            "应用更新" to YzIconKind.UPDATE,
            "调试日志" to YzIconKind.LOGS,
            "选集" to YzIconKind.EPISODES,
            "倍速" to YzIconKind.SPEED,
            "定时" to YzIconKind.TIMER,
            "全屏" to YzIconKind.FULLSCREEN,
            "内核" to YzIconKind.KERNEL,
            "主页" to YzIconKind.HOME,
            "设置" to YzIconKind.SETTINGS,
        )
        for ((title, kind) in expected) {
            assertEquals(title, kind, YzGlassIconPalette.kindOf(title))
        }
        // 设置入口色相彼此区分（12 入口至少 10 种起始色相）。
        val hues = expected.keys.take(12)
            .map { YzGlassIconPalette.huePair(it).startHue }.toSet()
        assertTrue("settings hues=$hues", hues.size >= 10)
    }

    @Test
    fun sourceTypesMapToDistinctKinds() {
        // 站源/接口/py 类型双区分（哥哥 2026-12-26 全 App 图标升级）。
        assertEquals(YzIconKind.PY_SOURCE, YzGlassIconPalette.kindOf("python"))
        assertEquals(YzIconKind.PY_SOURCE, YzGlassIconPalette.kindOf("py"))
        assertEquals(YzIconKind.JS_SOURCE, YzGlassIconPalette.kindOf("javascript"))
        assertEquals(YzIconKind.HTTP_SOURCE, YzGlassIconPalette.kindOf("http 接口"))
        assertEquals(YzIconKind.LINK, YzGlassIconPalette.kindOf("link"))
        assertEquals(YzIconKind.CODE, YzGlassIconPalette.kindOf("code"))
        val hues = listOf(YzIconKind.PY_SOURCE, YzIconKind.JS_SOURCE,
            YzIconKind.HTTP_SOURCE, YzIconKind.LINK, YzIconKind.FOLDER)
            .map { it.startHue }.toSet()
        assertEquals(5, hues.size)
    }

    @Test
    fun everyKindHasGlyphAndLegalGradient() {
        for (kind in YzIconKind.entries) {
            assertTrue(kind.name, kind.glyph.isNotBlank())
            assertTrue(kind.name, kind.startHue in 0f..360f)
            assertEquals(kind.name, YzGlassIconPalette.GRADIENT_SPAN,
                kind.endHue - kind.startHue, 0.001f)
            assertTrue(kind.name, kind.saturation in 0.3f..1f)
            assertTrue(kind.name, kind.lightness in 0.4f..0.65f)
        }
        // 尺寸令牌阶梯单调，图形比例统一。
        assertTrue(YzIconTileSize.compact < YzIconTileSize.standard)
        assertTrue(YzIconTileSize.standard < YzIconTileSize.rowSeat)
        assertTrue(YzIconTileSize.rowSeat < YzIconTileSize.large)
        assertTrue(YzIconTileSize.large < YzIconTileSize.hero)
        assertTrue(YzIconTileSize.GLYPH_RATIO in 0.45f..0.60f)
    }
}
