package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardInterfaceRulesTest {
    @Test fun `插件仓库功能区独占且主卡分组入口不丢不重复`() {
        assertEquals(
            listOf("interfaces", "player", "appearance", "danmaku",
                "tmdb", "backup", "update"),
            SettingsDashboardRules.MAIN_KEYS)
        assertEquals(SettingsDashboardRules.MAIN_KEYS,
            SettingsDashboardRules.mainEntries().map { it.key })
        assertEquals(
            listOf("配置管理", "播放源", "主题个性化", "弹幕",
                "TMDB 增强", "备份与恢复", "应用更新"),
            SettingsDashboardRules.mainEntries().map { it.title })
        val grouped = SettingsCatalog.CATEGORIES.flatMap {
            SettingsDashboardRules.groupEntries(it.key) }.map { it.key }
        assertEquals(listOf("badge", "quickimport", "cache", "incognito", "logs"),
            grouped.sortedBy { SettingsCatalog.ENTRIES.indexOfFirst { e -> e.key == it } })
        assertTrue(grouped.none { it in SettingsDashboardRules.MAIN_KEYS })
        // 插件仓库只在功能区出现：不在主卡、不在分组，搜索仍命中。
        assertTrue("plugins" !in grouped)
        assertEquals("plugins", SettingsDashboardRules.REPOSITORY_KEY)
        assertEquals(listOf("plugins"),
            SettingsCatalog.search("插件仓库").map { it.key })
        assertEquals(SettingsCatalog.ENTRIES.size,
            grouped.size + SettingsDashboardRules.MAIN_KEYS.size + 1)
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
        assertEquals("主题、日夜、底栏区块",
            SettingsDashboardRules.appearanceRowSubtitle(0))
        assertEquals("主题、日夜、底栏区块 · 已隐藏 2 个",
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
        assertEquals("已安装 · 可安装 · 导入文件/链接",
            SettingsDashboardRules.pluginStatus(null, 0))
        assertEquals("还没有插件 · 5 个区块可安装",
            SettingsDashboardRules.pluginStatus(0, 0))
        assertEquals("已装 5 个 · 启用 3 个 · 5 个区块可安装",
            SettingsDashboardRules.pluginStatus(5, 3))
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
