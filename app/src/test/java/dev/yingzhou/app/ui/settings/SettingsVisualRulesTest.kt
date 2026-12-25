package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** 大改造55·路F 视觉统一纯规则单测（本机无 Java，写好未运行）。 */
class SettingsVisualRulesTest {
    @Test fun selectionMotionAndLinesAreUnified() {
        assertEquals(180, SettingsVisualRules.SELECTION_ANIM_MS)
        assertEquals(2, SettingsVisualRules.THEME_DESCRIPTION_LINES)
        assertEquals(1, SettingsVisualRules.PLUGIN_DESCRIPTION_LINES)
    }

    @Test fun compactTokensAreUnifiedAndTouchSafe() {
        // 2026-12-25 全页紧凑令牌：各页共用，不再自写大间距/大图标座。
        assertEquals(10, SettingsVisualRules.PAGE_TOP_DP)
        assertEquals(10, SettingsVisualRules.SECTION_GAP_DP)
        assertEquals(8, SettingsVisualRules.INNER_GAP_DP)
        assertEquals(6, SettingsVisualRules.CHIP_GAP_DP)
        assertEquals(6, SettingsVisualRules.ROW_PAD_V_DP)
        assertEquals(34, SettingsVisualRules.ICON_SEAT_DP)
        assertEquals(32, SettingsVisualRules.CHEVRON_SEAT_DP)
        assertEquals(36, SettingsVisualRules.SEGMENT_MIN_DP)
        assertEquals(2, SettingsVisualRules.DESCRIPTION_MAX_LINES)
        assertEquals(2, SettingsVisualRules.SUBTITLE_MAX_LINES)
        // 图标座+上下内边距装得进行高，行高不低于规格/触摸下限。
        org.junit.Assert.assertTrue(
            SettingsVisualRules.ICON_SEAT_DP +
                SettingsVisualRules.ROW_PAD_V_DP * 2 <=
                SettingsInnerPageRules.ROW_MIN_DP)
        org.junit.Assert.assertTrue(SettingsInnerPageRules.ROW_MIN_DP >= 60)
    }

    @Test fun selectedBadgeCarriesCheckAndActionHint() {
        assertEquals("✓ 使用中",
            SettingsVisualRules.selectedBadgeLabel(true, "使用中", "点按切换"))
        assertEquals("点按切换",
            SettingsVisualRules.selectedBadgeLabel(false, "使用中", "点按切换"))
        assertEquals("✓ 使用中",
            SettingsVisualRules.selectedBadgeLabel(true, "使用中", "内置"))
        assertEquals("内置",
            SettingsVisualRules.selectedBadgeLabel(false, "使用中", "内置"))
    }

    @Test fun themeDescriptionCollapsesWhitespace() {
        assertEquals("雾白 叠层卡片",
            SettingsVisualRules.themeCardDescription(" 雾白\n  叠层卡片 ", "映舟"))
    }

    @Test fun themeDescriptionFallsBackWithoutFabricating() {
        assertEquals("作者 阿舟 · 点按预览整套效果",
            SettingsVisualRules.themeCardDescription("  ", " 阿舟 "))
        assertEquals("暂无简介 · 点按预览整套效果",
            SettingsVisualRules.themeCardDescription("", ""))
    }

    @Test fun compactOneLineKeepsFirstSentenceShort() {
        assertEquals("书架、发现、书源",
            SettingsVisualRules.compactOneLine("书架、发现、书源\n已启用 · 底栏已出现"))
        assertEquals("一二三四五…",
            SettingsVisualRules.compactOneLine("一二三四五六七八", maxChars = 5))
        assertEquals("", SettingsVisualRules.compactOneLine("  \n "))
    }

    @Test fun pluginCompactSubtitlesAreOneLine() {
        assertEquals("功能 · v1.0.0 · 已启用",
            SettingsVisualRules.pluginCompactSubtitle("功能", "1.0.0", true))
        assertEquals("插件 · 已禁用",
            SettingsVisualRules.pluginCompactSubtitle("插件", "", false))
        assertEquals("原生模块 · .so 随包 · FFmpeg 软解",
            SettingsVisualRules.registryCompactSubtitle(
                "原生模块 · .so 随包", "", "FFmpeg 软解 + MediaCodec\n停用后不再被选择"))
    }

    @Test fun pluginDescriptionAndStateLabel() {
        assertEquals("一行 简介", SettingsVisualRules.pluginRowDescription("一行\n简介"))
        assertEquals("", SettingsVisualRules.pluginRowDescription("   "))
        assertEquals("已启用", SettingsVisualRules.pluginStateLabel(true))
        assertEquals("已禁用", SettingsVisualRules.pluginStateLabel(false))
    }
}
