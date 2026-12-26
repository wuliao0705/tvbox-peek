package dev.yingzhou.app.ui.drama

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// 优化55·路D：短剧页签方向/底栏可见性/动效规格。本机无 Java，未运行。
class DramaZoneMotion55Test {
    @Test fun tabDirection() {
        assertEquals(1, dramaTabMotionDirection(0, 2))
        assertEquals(-1, dramaTabMotionDirection(2, 0))
        assertEquals(0, dramaTabMotionDirection(1, 1))
    }

    @Test fun bottomBarOnlyOnBrowseLayer() {
        // 浏览/推荐流：底栏（含返回主页）常驻。
        assertTrue(dramaBottomBarVisible(hasDetail = false, clean = false))
        // 详情播放层 / 清屏沉浸：底栏退场，不压播放画面。
        assertFalse(dramaBottomBarVisible(hasDetail = true, clean = false))
        assertFalse(dramaBottomBarVisible(hasDetail = false, clean = true))
        assertFalse(dramaBottomBarVisible(hasDetail = true, clean = true))
    }

    @Test fun tabDestinationIsolatedFromSourcePicker() {
        // 页签与选源弹层状态隔离：有无源，浏览/收藏都真切页签，
        // 无源在页签内显空态；选源只由换源键打开。返回主页恒退出。
        for (hasSite in listOf(false, true)) {
            for (index in 0..2)
                assertEquals(DramaTabDestination.SWITCH_TAB, dramaTabDestination(index, hasSite))
            assertEquals(DramaTabDestination.EXIT_HOME, dramaTabDestination(3, hasSite))
        }
    }

    @Test fun motionHierarchy() {
        assertTrue(DRAMA_TAB_ENTER_MS < DRAMA_PUSH_ENTER_MS)
        assertTrue(DRAMA_TAB_RISE_DP < DRAMA_PUSH_RISE_DP)
        assertTrue(DRAMA_TAB_SLIDE_DP in 8..48)
    }
}
