package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardInterfaceRulesTest {
    @Test fun `主卡分组入口不丢不重复且无插件入口`() {
        // 2026-12-26 重新划分：无常用功能主卡，四组摊开全部入口。
        assertEquals(emptyList<String>(), SettingsDashboardRules.MAIN_KEYS)
        assertEquals(listOf("内容与播放", "外观与显示", "数据与隐私", "系统维护"),
            SettingsCatalog.CATEGORIES.map { it.title })
        assertEquals(listOf("interfaces", "player", "danmaku", "tmdb"),
            SettingsDashboardRules.groupEntries("content").map { it.key })
        assertEquals(listOf("appearance", "badge"),
            SettingsDashboardRules.groupEntries("appearance").map { it.key })
        assertEquals(listOf("cache", "incognito"),
            SettingsDashboardRules.groupEntries("data").map { it.key })
        val grouped = SettingsCatalog.CATEGORIES.flatMap {
            SettingsDashboardRules.groupEntries(it.key) }.map { it.key }
        assertEquals(listOf("interfaces", "player", "danmaku", "tmdb",
            "appearance", "badge", "cache", "incognito",
            "logs", "backup", "update"),
            grouped.sortedBy { SettingsCatalog.ENTRIES.indexOfFirst { e -> e.key == it } })
        assertTrue(grouped.none { it in SettingsDashboardRules.MAIN_KEYS })
        // 最后组系统维护，调试日志/备份/应用更新，更新最后。
        assertEquals("系统维护", SettingsCatalog.category("about")?.title)
        assertEquals(listOf("logs", "backup", "update"),
            SettingsDashboardRules.groupEntries("about").map { it.key })
        // 插件模式已删：无插件入口，主卡+分组即全部入口。
        assertTrue("plugins" !in grouped)
        assertTrue(SettingsCatalog.search("插件仓库").isEmpty())
        assertEquals(SettingsCatalog.ENTRIES.size,
            grouped.size + SettingsDashboardRules.MAIN_KEYS.size)
    }
    @Test fun `页头副题报版本与当前接口真值`() {
        assertEquals("映舟 0.16.39 · 当前接口 本地自定义",
            SettingsDashboardRules.headerSubtitle("0.16.39", "本地自定义", 9))
        assertEquals("映舟 0.16.39 · 还没有接口配置",
            SettingsDashboardRules.headerSubtitle("0.16.39", null, 0))
        assertEquals("映舟 0.16.39 · 未选择接口",
            SettingsDashboardRules.headerSubtitle("0.16.39", null, 3))
    }
    @Test fun `日夜直达真切换`() {
        assertEquals("light", SettingsDashboardRules.toggledThemeMode("dark"))
        assertEquals("dark", SettingsDashboardRules.toggledThemeMode("light"))
        assertEquals("dark", SettingsDashboardRules.toggledThemeMode("system"))
        assertEquals("跟随系统", SettingsDashboardRules.themeModeLabel("system"))
    }
    @Test fun `行内状态只报真值不露地址与Token`() {
        assertEquals("还没有配置 · 点按添加",
            SettingsDashboardRules.interfaceStatus(null, 0))
        assertEquals("9 个配置 · 当前本地自定义",
            SettingsDashboardRules.interfaceStatus("本地自定义", 9))
        assertEquals("3 个配置 · 未选择",
            SettingsDashboardRules.interfaceStatus(null, 3))
        assertEquals("Exo 内核 · 解码与缓冲",
            SettingsDashboardRules.playerStatus("Exo"))
        assertEquals("浅色 · 全部区块显示中",
            SettingsDashboardRules.appearanceStatus("light", 0))
        assertEquals("深色 · 已隐藏 2 个区块",
            SettingsDashboardRules.appearanceStatus("dark", 2))
        assertEquals("主题库 · 日夜 · 首页布局",
            SettingsDashboardRules.appearanceRowSubtitle(0))
        assertEquals("主题库 · 日夜 · 首页布局 · 已隐藏 2 个区块",
            SettingsDashboardRules.appearanceRowSubtitle(2))
        assertEquals("已关闭", SettingsDashboardRules.danmakuStatus(false, true))
        assertEquals("已启用 · 服务已设置",
            SettingsDashboardRules.danmakuStatus(true, true))
        assertEquals("已启用 · 未设置服务地址",
            SettingsDashboardRules.danmakuStatus(true, false))
        assertEquals("已关闭", SettingsDashboardRules.tmdbStatus(false, true))
        assertEquals("已开启 · Token 已保存",
            SettingsDashboardRules.tmdbStatus(true, true))
        assertEquals("已开启 · 未填 Token",
            SettingsDashboardRules.tmdbStatus(true, false))
        // 插件模式已删（见首测），pluginStatus 旧断言随之移除，不复活死代码。
        assertEquals("接口、设置、收藏历史",
            SettingsDashboardRules.backupStatus(null, null))
        assertEquals("历史 12 条 · 收藏 4 条 · 接口与设置",
            SettingsDashboardRules.backupStatus(12, 4))
    }
    @Test fun `右值只给播放器外观关于其余箭头`() {
        assertEquals("Exo", SettingsDashboardRules
            .mainTrailingValue("player", "Exo", "light", "0.16.39"))
        assertEquals("浅色", SettingsDashboardRules
            .mainTrailingValue("appearance", "Exo", "light", "0.16.39"))
        assertEquals("0.16.39", SettingsDashboardRules
            .mainTrailingValue("update", "Exo", "light", "0.16.39"))
        for (key in listOf("interfaces", "danmaku", "tmdb", "plugins", "backup"))
            assertNull(SettingsDashboardRules
                .mainTrailingValue(key, "Exo", "light", "0.16.39"))
    }
    @Test fun `接口异常置顶当前次之组内保序`() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(listOf("b", "d", "a", "c"), orderInterfaces(ids,
            isError = { it == "b" || it == "d" }, isCurrent = { it == "a" }))
    }
    @Test fun `横幅切换下一个并回绕`() {
        assertEquals("b", nextInterfaceId(listOf("a", "b"), "a"))
        assertEquals("a", nextInterfaceId(listOf("a", "b"), "b"))
        assertNull(nextInterfaceId(listOf("a"), "a"))
    }
}
