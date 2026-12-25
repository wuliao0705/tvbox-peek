package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 播放功能面板页签化（2026-12-25）：分组独立，不再一页堆满。 */
class PlaybackFunctionPanelTabsTest {

    @Test fun `tabs fixed order play danmaku subtitle picture more`() {
        assertEquals(
            listOf("播放", "弹幕", "字幕音轨", "画面", "更多"),
            FunctionPanelTabs.tabs.map { it.label })
        // 每页签有自己的彩色图标块 glyph，不共用一枚。
        assertEquals(5, FunctionPanelTabs.tabs.map { it.icon }.distinct().size)
    }

    @Test fun `subtitle track badge only from real track`() {
        assertEquals("中字",
            PlayerReferenceChromeRules.subtitleLabel("zh-CN", true))
        assertEquals("英字",
            PlayerReferenceChromeRules.subtitleLabel("en", true))
        assertEquals("字幕",
            PlayerReferenceChromeRules.subtitleLabel(null, true))
        assertNull(PlayerReferenceChromeRules.subtitleLabel("zh", false))
        assertEquals(
            listOf("1080P", "SDR", "AVC", "AAC", "立体声", "中字"),
            PlayerReferenceChromeRules.codecBadges(
                1920, 1080, "video/avc", "avc1", 3,
                "audio/mp4a-latm", "mp4a", 2, subtitle = "中字"))
    }

    @Test fun `immersive quality yields to real track badges`() {
        // 真实轨道徽章在场：文本画质/编码合并徽章让位不重复；
        // 评分/产地/规格/线路保留。无轨道徽章时全保留。
        assertFalse(PlayerReferenceChromeRules.keepImmersiveKind("QUALITY", 3))
        assertFalse(PlayerReferenceChromeRules.keepImmersiveKind("CODEC", 3))
        assertTrue(PlayerReferenceChromeRules.keepImmersiveKind("RATING", 3))
        assertTrue(PlayerReferenceChromeRules.keepImmersiveKind("AREA", 3))
        assertTrue(PlayerReferenceChromeRules.keepImmersiveKind("SPEC", 3))
        assertTrue(PlayerReferenceChromeRules.keepImmersiveKind("LINE", 3))
        assertTrue(PlayerReferenceChromeRules.keepImmersiveKind("QUALITY", 0))
    }
}
