package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

/** 大改造55·路F 视觉统一纯规则单测（本机无 Java，写好未运行）。 */
class SettingsVisualRulesTest {
    @Test fun selectionMotionAndLinesAreUnified() {
        assertEquals(180, SettingsVisualRules.SELECTION_ANIM_MS)
        assertEquals(2, SettingsVisualRules.THEME_DESCRIPTION_LINES)
        assertEquals(2, SettingsVisualRules.PLUGIN_DESCRIPTION_LINES)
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

    @Test fun pluginDescriptionAndStateLabel() {
        assertEquals("一行 简介", SettingsVisualRules.pluginRowDescription("一行\n简介"))
        assertEquals("", SettingsVisualRules.pluginRowDescription("   "))
        assertEquals("已启用", SettingsVisualRules.pluginStateLabel(true))
        assertEquals("已禁用", SettingsVisualRules.pluginStateLabel(false))
    }
}
