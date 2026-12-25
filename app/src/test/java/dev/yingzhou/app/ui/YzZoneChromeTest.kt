package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** 四专区统一骨架纯规则（哥哥 2026-12-26 大改造）。 */
class YzZoneChromeTest {
    @Test fun fourZonesShareSkeleton() {
        assertEquals(listOf("阅读专区", "直播专区", "音乐专区", "导入源专区"),
            YzZone.entries.map { it.label })
        assertEquals(21f, YzZoneSpec.TITLE_SP)
        assertEquals(16f, YzZoneSpec.SECTION_TITLE_SP)
    }

    @Test fun subtitleOnlyRealState() {
        assertEquals("", yzZoneSubtitle(YzZone.MUSIC, ""))
        assertEquals("", yzZoneSubtitle(YzZone.MUSIC, "音乐专区"))
        assertEquals("已启用 2/5 条", yzZoneSubtitle(YzZone.MUSIC, " 已启用 2/5 条 "))
    }

    @Test fun countLabelNoFakeNumbers() {
        assertEquals("", yzZoneCountLabel(null, "频道"))
        assertEquals("", yzZoneCountLabel(0, "频道"))
        assertEquals("60 频道", yzZoneCountLabel(60, "频道"))
    }
}
