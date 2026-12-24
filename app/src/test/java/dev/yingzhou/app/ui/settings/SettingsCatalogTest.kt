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
        assertEquals(listOf("appearance"),
            SettingsCatalog.search("网盘").map { it.key })
        assertEquals(listOf("backup"), SettingsCatalog.search("数据 备份").map { it.key })
        // 外观（底栏区块）与插件中心（区块插件）都真含区块功能，两项都命中。
        assertEquals(listOf("appearance", "plugins"),
            SettingsCatalog.search("区块").map { it.key })
        // 壁纸显示全 App 已禁用、无设置入口，搜索不应命中外观页冒充有此功能。
        assertTrue(SettingsCatalog.search("壁纸").isEmpty())
        assertTrue(SettingsCatalog.search("").isEmpty())
        assertTrue(SettingsCatalog.search("不存在的功能xyz").isEmpty())
        assertEquals(13, SettingsCatalog.ENTRIES.size)
        assertEquals(listOf("incognito"),
            SettingsCatalog.search("无痕").map { it.key })
        // 分类显示入口真登记：搜「分类显示/几卡一行」命中且只命中它。
        assertEquals(listOf("categorydisplay"),
            SettingsCatalog.search("分类显示").map { it.key })
        assertEquals(listOf("categorydisplay"),
            SettingsCatalog.search("几卡一行").map { it.key })
        assertEquals("appearance",
            SettingsCatalog.ENTRIES.first { it.key == "categorydisplay" }.category)
        assertTrue(SettingsCatalog.ENTRIES.none {
            it.key in setOf("live", "cloudpan", "telegram", "music", "blocks") })
    }
}
