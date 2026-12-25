package dev.yingzhou.app.ui.drama

import org.junit.Assert.*
import org.junit.Test

/** 导入源区逐页升级纯规则。本机无 JDK，未运行。 */
class ImportZoneUpgradeTest {
    @Test fun statusAndHeader() {
        assertEquals("使用中", ImportZoneUpgrade.sourceStatusLabel(true, "短剧"))
        assertEquals("电影", ImportZoneUpgrade.sourceStatusLabel(false, "电影"))
        assertEquals("短剧专区" to "浏览", ImportZoneUpgrade.browseHeader("短剧", false))
        assertEquals("短剧专区" to "收藏", ImportZoneUpgrade.browseHeader("短剧", true))
    }
    @Test fun posterBadgePriority() {
        assertEquals("01" to "top-start", ImportZoneUpgrade.posterBadge(1, true, "全80集", "剧名"))
        assertEquals("文件夹" to "top-end", ImportZoneUpgrade.posterBadge(null, true, "全80集", "剧名"))
        assertEquals("全80集" to "bottom-start", ImportZoneUpgrade.posterBadge(null, false, "全80集", "剧名"))
        assertNull(ImportZoneUpgrade.posterBadge(null, false, "剧名", "剧名"))
    }
    @Test fun sheetAndRoute() {
        assertEquals(listOf("title", "current", "groups", "import"),
            ImportZoneUpgrade.sourceSheetSections(true, 2))
        assertNull(ImportZoneUpgrade.routeChipLabel(0, 1, true))
        assertEquals("✓ 线路 2", ImportZoneUpgrade.routeChipLabel(1, 3, true))
        assertEquals("✓ 精选", ImportZoneUpgrade.categoryLabel("精选", true))
        assertEquals(20, ImportZoneUpgrade.ICON_DP)
    }
}

class ImportIconTileMotionTest {
    @org.junit.Test fun paletteAndMotion() {
        org.junit.Assert.assertNotEquals(
            ImportZoneUpgrade.iconPalette("film"), ImportZoneUpgrade.iconPalette("folder"))
        org.junit.Assert.assertEquals(0, ImportZoneUpgrade.staggerDelayMs(2, true))
    }
}
