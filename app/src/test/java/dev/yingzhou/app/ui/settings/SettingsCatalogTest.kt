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
        assertEquals(listOf("danmaku"),
            SettingsCatalog.search("弹幕").map { it.key })
        assertTrue(SettingsCatalog.entriesIn("tools").map { it.key }
            .containsAll(listOf("tmdb", "danmaku")))
        assertEquals(listOf("appearance"),
            SettingsCatalog.search("网盘").map { it.key })
        assertEquals(listOf("backup"), SettingsCatalog.search("数据 备份").map { it.key })
        // 插件模式已删：搜「插件」无入口命中，区块只命中外观。
        assertTrue(SettingsCatalog.search("插件").isEmpty())
        assertEquals(listOf("appearance"),
            SettingsCatalog.search("区块").map { it.key })
        // 壁纸已真接线进主题个性化独立页：搜「壁纸/背景图」命中且只命中外观。
        assertEquals(listOf("appearance"),
            SettingsCatalog.search("壁纸").map { it.key })
        assertEquals(listOf("appearance"),
            SettingsCatalog.search("背景图").map { it.key })
        assertTrue(SettingsCatalog.search("").isEmpty())
        assertTrue(SettingsCatalog.search("不存在的功能xyz").isEmpty())
        assertEquals(12, SettingsCatalog.ENTRIES.size)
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

class SettingsEntryDestinationTest {
    @org.junit.Test
    fun `每键有真去向未知明说不支持`() {
        org.junit.Assert.assertTrue(
            SettingsEntryDestinations.unsupportedCatalogKeys().isEmpty())
        org.junit.Assert.assertEquals(SettingsEntryDestination.EXTERNAL,
            SettingsEntryDestinations.of("interfaces"))
        org.junit.Assert.assertEquals(SettingsEntryDestination.EXTERNAL,
            SettingsEntryDestinations.of("logs"))
        org.junit.Assert.assertEquals(SettingsEntryDestination.INLINE,
            SettingsEntryDestinations.of("update"))
        org.junit.Assert.assertEquals(SettingsEntryDestination.INLINE,
            SettingsEntryDestinations.of("categorydisplay"))
        org.junit.Assert.assertEquals(SettingsEntryDestination.UNSUPPORTED,
            SettingsEntryDestinations.of("no-such-entry"))
    }
}
