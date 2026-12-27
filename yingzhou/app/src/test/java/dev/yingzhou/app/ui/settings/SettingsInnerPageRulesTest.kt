package dev.yingzhou.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 内页重设53·路E 纯规则单测（本机无 Java，写好未运行）。 */
class SettingsInnerPageRulesTest {
    @Test fun widthAndColumns() {
        assertEquals(840, SettingsInnerPageRules.MAX_WIDTH_DP)
        assertEquals(1, SettingsInnerPageRules.columnsForWidth(719))
        assertEquals(2, SettingsInnerPageRules.columnsForWidth(720))
        assertEquals(2, SettingsInnerPageRules.columnsForWidth(1280))
        assertEquals(62, SettingsInnerPageRules.ROW_MIN_DP) // 2026-12-25 紧凑化 70→62，仍 ≥规格下限 60
    }

    @Test fun splitKeepsReadingOrder() {
        val items = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf(items), SettingsInnerPageRules.splitColumns(items, 1))
        assertEquals(
            listOf(listOf("a", "c", "e"), listOf("b", "d")),
            SettingsInnerPageRules.splitColumns(items, 2))
        assertTrue(SettingsInnerPageRules.splitColumns(emptyList<String>(), 2).isEmpty())
    }

    @Test fun dangerTiers() {
        val destructive = SettingsInnerPageRules.DangerTier.CONFIRM_DESTRUCTIVE
        val confirm = SettingsInnerPageRules.DangerTier.CONFIRM
        val none = SettingsInnerPageRules.DangerTier.NONE
        assertEquals(destructive, SettingsInnerPageRules.dangerTier("删除接口"))
        assertEquals(destructive, SettingsInnerPageRules.dangerTier("卸载插件"))
        assertEquals(destructive, SettingsInnerPageRules.dangerTier("清空日志"))
        assertEquals(destructive, SettingsInnerPageRules.dangerTier("退出登录"))
        assertEquals(destructive, SettingsInnerPageRules.dangerTier("清除 Token"))
        assertEquals(confirm, SettingsInnerPageRules.dangerTier("恢复默认"))
        assertEquals(confirm, SettingsInnerPageRules.dangerTier("回滚上一版"))
        assertEquals(none, SettingsInnerPageRules.dangerTier("保存设置"))
    }

    @Test fun maskedPreviewNeverEchoesPayload() {
        val secret = "https://example.com/sub?token=SECRET123"
        val masked = SettingsInnerPageRules.maskedPreview(secret)
        assertTrue(masked.contains("example.com"))
        assertFalse(masked.contains("SECRET123"))
        assertFalse(masked.contains("/sub"))
        assertEquals("空内容", SettingsInnerPageRules.maskedPreview("  "))
        assertFalse(SettingsInnerPageRules.maskedPreview("{\"token\":\"abc\"}")
            .contains("abc"))
    }

    @Test fun danmakuSummaryHidesAddress() {
        assertEquals("已启用 · 服务已设置",
            SettingsInnerPageRules.danmakuSummary(true, true))
        assertEquals("已关闭 · 未设置服务地址",
            SettingsInnerPageRules.danmakuSummary(false, false))
    }
}
