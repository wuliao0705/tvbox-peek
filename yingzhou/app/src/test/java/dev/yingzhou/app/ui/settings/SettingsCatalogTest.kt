package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    @Test
    fun `每个功能只归一个已知分类且不重复`() {
        val keys = SettingsCatalog.ENTRIES.map { it.key }
        assertEquals(keys.size, keys.distinct().size)
        assertTrue(SettingsCatalog.ENTRIES.all {
            SettingsCatalog.category(it.category) != null })
        assertEquals(SettingsCatalog.CATEGORIES.map { it.key }, SettingsOrder.DEFAULT)
        assertTrue(SettingsCatalog.CATEGORIES.all {
            SettingsCatalog.entriesIn(it.key).isNotEmpty() })
    }

    @Test
    fun `搜索跨分类命中且多词全中`() {
        assertEquals(listOf("danmaku", "quickimport"),
            SettingsCatalog.search("弹幕").map { it.key })
        assertTrue(SettingsCatalog.entriesIn("tools").map { it.key }
            .containsAll(listOf("tmdb", "danmaku")))
        assertEquals(setOf("cloudpan", "appearance"),
            SettingsCatalog.search("网盘").map { it.key }.toSet())
        assertEquals(listOf("backup"), SettingsCatalog.search("数据 备份").map { it.key })
        assertEquals(setOf("blocks", "appearance"),
            SettingsCatalog.search("区块").map { it.key }.toSet())
        assertTrue(SettingsCatalog.search("").isEmpty())
        assertTrue(SettingsCatalog.search("不存在的功能xyz").isEmpty())
    }
}
