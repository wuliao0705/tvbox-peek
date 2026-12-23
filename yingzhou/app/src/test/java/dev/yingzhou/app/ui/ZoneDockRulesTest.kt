package dev.yingzhou.app.ui

import dev.yingzhou.app.music.MusicZoneTab
import dev.yingzhou.app.ui.live.LiveZoneTab
import org.junit.Assert.*
import org.junit.Test

/**
 * 优化36 底栏统一：各区块键数 4–5、返回主页恒末位、插件页签宿主清洗、
 * 根底栏插件附加项不挤爆格宽、Archive 阅读簇宽与主界面阅读 dock 同公式。
 */
class ZoneDockRulesTest {
    @Test fun builtInZoneKeyCountsAreFourOrFive() {
        // 阅读四键口径（书架/发现/书源+返回主页）、导入源 3+1、
        // 直播/音乐 4 页签+返回主页，全部落在 4–5 统一区间。
        assertTrue(ZoneDockRules.zoneKeyCountInRange(3))
        assertEquals(5, LiveZoneTab.entries.size + 1)
        assertEquals(5, MusicZoneTab.entries.size + 1)
        assertTrue(ZoneDockRules.zoneKeyCountInRange(LiveZoneTab.entries.size))
        assertTrue(ZoneDockRules.zoneKeyCountInRange(MusicZoneTab.entries.size))
        assertFalse(ZoneDockRules.zoneKeyCountInRange(2))
        assertFalse(ZoneDockRules.zoneKeyCountInRange(5))
    }

    @Test fun returnHomeIsFixedLabelAndIcon() {
        assertEquals("返回主页", ZoneDockRules.RETURN_HOME_LABEL)
        assertEquals("arrow", ZoneDockRules.RETURN_HOME_ICON)
        assertEquals(4, ZoneDockRules.MAX_ZONE_TABS)
    }

    @Test fun pluginTabsCannotImpersonateOrOverflow() {
        val tabs = ZoneDockRules.sanitizeZoneTabs(listOf(
            "返回主页" to "arrow",      // 冒名逃生口：丢弃，宿主恒末位自画
            "首页" to "home",           // 冒名主页：丢弃
            "  书架  " to "bookmark",   // 去空白保留
            "打开书架页面" to "",        // 标签截 4 字、图标缺省 plug
            "书架" to "book",           // 同名去重
            "发现" to "compass",
            "我的" to "user",
            "设置" to "settings",       // 超过 4 页签封顶丢弃（正文按钮仍在）
        ))
        assertEquals(listOf(
            "书架" to "bookmark",
            "打开书架" to "plug",
            "发现" to "compass",
            "我的" to "user",
        ), tabs)
        assertTrue(tabs.size + 1 in
            ZoneDockRules.MIN_ZONE_KEYS..ZoneDockRules.MAX_ZONE_KEYS)
    }

    @Test fun pluginTabsEmptyStaysEmpty() {
        // 插件没声明动作时宿主不编造假页签（底栏只剩区块首页+返回主页，
        // 键数不足 4 的缺口如实保留，不摆假按钮凑数）。
        assertTrue(ZoneDockRules.sanitizeZoneTabs(emptyList()).isEmpty())
        assertTrue(ZoneDockRules.sanitizeZoneTabs(
            listOf("" to "plug", "返回主页" to "arrow")).isEmpty())
    }

    @Test fun rootPluginExtrasCappedByTotalKeys() {
        // 默认 6 入口全显：只渲染 1 个插件入口，总键 7 格宽收窄约 6%；
        // 隐藏 1 个内置区块后第 2 个插件入口补位；入口越少放行越多但
        // 不超过注册表请求数。
        assertEquals(1, ZoneDockRules.rootExtraCap(6, 2))
        assertEquals(2, ZoneDockRules.rootExtraCap(5, 2))
        assertEquals(2, ZoneDockRules.rootExtraCap(2, 2))
        assertEquals(0, ZoneDockRules.rootExtraCap(6, 0))
        assertEquals(0, ZoneDockRules.rootExtraCap(7, 2))
        assertEquals(7, ZoneDockRules.ROOT_MAX_KEYS)
    }

    @Test fun archiveClusterMatchesReadingDockWidth() {
        // Archive 阅读簇宽 = 54×4.36+8 = 243.44，与 GlassBottomBar 阅读
        // 模式（书架1.18/发现1.10/书源.98/返回主页1.10）同宽居中；
        // 412dp 屏两侧各留约 84dp，远大于最小留边 12 不贴边。
        assertEquals(243.44f, ZoneDockRules.archiveClusterWidthDp(), .01f)
        assertTrue((412f - ZoneDockRules.archiveClusterWidthDp()) / 2f >
            YzChromeSpec.dockSideDp)
        // 规格令牌仍是唯一源：高/图标/标签/悬浮距与优化16 一致。
        assertEquals(62, YzChromeSpec.dockHeightDp)
        assertEquals(22, YzChromeSpec.dockIconDp)
        assertEquals(11, YzChromeSpec.dockLabelSp)
        assertEquals(12, YzChromeSpec.dockLiftDp)
    }
}
