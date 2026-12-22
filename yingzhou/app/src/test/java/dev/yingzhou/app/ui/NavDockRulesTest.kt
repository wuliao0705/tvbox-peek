package dev.yingzhou.app.ui

import org.junit.Assert.*
import org.junit.Test

/** 居中紧凑 dock：格宽取自然值不平铺，窄屏收窄有下限，项少 dock 窄。 */
class NavDockRulesTest {
    @Test fun dockDoesNotStretchAcrossWideScreen() {
        // 412dp 屏 6 项：自然格宽 54，dock 总宽 332，左侧留白而非整宽平铺。
        assertEquals(54f, navDockCellDp(412f, 6, 1f), .01f)
        assertEquals(332f, navDockWidthDp(412f, 6, 1f), .01f)
        assertTrue(navDockWidthDp(412f, 6, 1f) < 412f - 24f)
        // 平板宽屏同样不拉长。
        assertEquals(332f, navDockWidthDp(1024f, 6, 1f), .01f)
    }

    @Test fun fewerItemsMakeNarrowerDock() {
        assertTrue(navDockWidthDp(412f, 4, 1f) < navDockWidthDp(412f, 6, 1f))
        assertEquals(224f, navDockWidthDp(412f, 4, 1f), .01f)
    }

    @Test fun narrowScreenShrinksCellsButKeepsTouchFloor() {
        // 320dp 屏 6 项：可用 (320-32)/6=48，格宽收窄到 48 仍可点。
        assertEquals(48f, navDockCellDp(320f, 6, 1f), .01f)
        // 极窄 280dp：格宽不低于 40 下限（可用空间更小时以可用为准不溢出）。
        val cell = navDockCellDp(280f, 6, 1f)
        assertTrue(cell >= 40f)
        assertTrue(navDockWidthDp(280f, 6, 1f) <= 280f - 24f + .01f)
    }

    @Test fun musicDockMatchesRootCellWidth() {
        // 音乐底栏 = 4 页签 + 返回主页共 5 项，与主页共用 GlassBottomBar：
        // 412dp 屏格宽同为自然值 54（与主页 6 项一致），dock 宽 278 居中悬浮，
        // 不再是整宽平铺的实色条。
        assertEquals(54f, navDockCellDp(412f, 5, 1f), .01f)
        assertEquals(navDockCellDp(412f, 6, 1f), navDockCellDp(412f, 5, 1f), .01f)
        assertEquals(278f, navDockWidthDp(412f, 5, 1f), .01f)
        assertTrue(navDockWidthDp(412f, 5, 1f) < 412f - 24f)
    }

    @Test fun chromeSpecIsSingleSourceForAllZones() {
        // 优化16：主界面/音乐/导入源/阅读底栏与功能键同一规格令牌，
        // Archive 阅读底栏 dimens 同值对齐（高62/图标22/底距12/透镜52）。
        assertEquals(62, YzChromeSpec.dockHeightDp)
        assertEquals(62, navigationHeight(1f))
        assertEquals(12, YzChromeSpec.dockLiftDp)
        assertEquals(12, NavLift)
        assertEquals(22, YzChromeSpec.dockIconDp)
        assertEquals(11, YzChromeSpec.dockLabelSp)
        assertEquals(52, YzChromeSpec.dockHeightDp - 2 * YzChromeSpec.dockInsetDp)
        assertEquals(48, YzChromeSpec.actionSeatDp)
        assertEquals(22, YzChromeSpec.actionIconDp)
        assertEquals(8, YzChromeSpec.actionGapDp)
    }

    @Test fun largeFontGrowsDockHeightFromScaleOne() {
        // 22轮18：高度从 1.0 起随字号增长，大字体标签不被裁。
        assertEquals(62, navigationHeight(1f))
        assertEquals(62, navigationHeight(0.85f))
        assertTrue(navigationHeight(1.15f) > 62)
        assertTrue(navigationHeight(1.3f) > navigationHeight(1.15f))
        assertEquals(78, navigationHeight(2f))
        assertTrue(navigationHeight(3f) > navigationHeight(2f))
    }

    @Test fun largeFontWidensCellsSlightly() {
        assertTrue(navDockCellDp(412f, 4, 1.3f) > navDockCellDp(412f, 4, 1f))
        assertEquals(0f, navDockCellDp(412f, 0, 1f), .01f)
        assertEquals(0f, navDockWidthDp(412f, 0, 1f), .01f)
    }
}
