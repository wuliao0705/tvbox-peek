package dev.yingzhou.app.ui.reader

import org.junit.Assert.*
import org.junit.Test

/** 阅读区逐页升级纯规则。本机无 JDK，未运行（魔搭构建时跑）。 */
class ReaderZoneUpgradeTest {
    @Test fun badgesSplitFromTitle() {
        assertEquals(listOf("有更新", "置顶"), ReaderZoneUpgrade.shelfBadges(true, true))
        assertEquals(emptyList<String>(), ReaderZoneUpgrade.shelfBadges(false, false))
    }
    @Test fun progressOnlyWhenKnown() {
        assertNull(ReaderZoneUpgrade.readingProgress(3, 0))
        assertEquals(0.5f, ReaderZoneUpgrade.readingProgress(4, 10)!!, 0.001f)
        assertEquals("已读 5 / 10 章 · 50%", ReaderZoneUpgrade.progressLabel(4, 10))
        assertEquals("", ReaderZoneUpgrade.progressLabel(4, 0))
        assertFalse(ReaderZoneUpgrade.continueShowsProgress(0))
    }
    @Test fun discoveryBadgesAndMeta() {
        assertEquals("已在书架" to "3 个源", ReaderZoneUpgrade.discoveryCoverBadges(true, " 3 个源 "))
        assertEquals("" to "", ReaderZoneUpgrade.discoveryCoverBadges(false, ""))
        assertEquals("作者 · 连载 · 更新 · 第9章",
            ReaderZoneUpgrade.discoveryMeta("作者", "连载", "第9章", "2026-01-01"))
        assertEquals("作者", ReaderZoneUpgrade.discoveryMeta("作者", "作者", "", ""))
    }
    @Test fun sourceRowMetaAndActions() {
        assertEquals("JSON · 默认 · example.com · 需登录 · 120ms",
            ReaderZoneUpgrade.sourceRowMeta("JSON", "默认", "example.com", true, 0, 120, false, true))
        assertTrue(ReaderZoneUpgrade.sourceRowMeta("Python", "", null, false, null, null, true, false)
            .contains("未分组"))
        assertEquals(listOf("switch", "more"), ReaderZoneUpgrade.sourceRowActions(false, false))
        assertEquals(listOf("drag"), ReaderZoneUpgrade.sourceRowActions(false, true))
    }
    @Test fun detailAndInkDistribution() {
        val (a, b) = ReaderZoneUpgrade.detailActionWeights(false)
        assertTrue(b > a)
        assertEquals(listOf("目录", "朗读", "界面", "设置"), ReaderZoneUpgrade.inkToolRows(false)[1])
        assertEquals(1, ReaderZoneUpgrade.inkToolRows(true).size)
        assertEquals(20, ReaderZoneUpgrade.ICON_DP)
        assertTrue(ReaderZoneUpgrade.COVER_RADIUS_DP in 12..14)
    }
}

class ReaderIconTileMotionTest {
    @org.junit.Test fun palettePerFunctionAndMotion() {
        org.junit.Assert.assertNotEquals(
            ReaderZoneUpgrade.iconPalette("search"), ReaderZoneUpgrade.iconPalette("favorite"))
        org.junit.Assert.assertEquals(0, ReaderZoneUpgrade.staggerDelayMs(3, true))
        org.junit.Assert.assertEquals(90, ReaderZoneUpgrade.staggerDelayMs(3, false))
        org.junit.Assert.assertEquals(240, ReaderZoneUpgrade.staggerDelayMs(99, false))
        org.junit.Assert.assertFalse(ReaderZoneUpgrade.motionEnabled(true))
    }
}
