package io.legado.app.ui.book.read

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YingzhouReadMenuLayoutTest {

    @Test
    fun `local book without cloud or custom hides duplicate second row`() {
        assertFalse(
            YingzhouReadMenuLayout.shouldShowActionBar(
                showAddition = true,
                isLocalBook = true,
                showCloudIcon = false,
                showCustomButton = false
            )
        )
    }

    @Test
    fun `action row stays when it has real actions`() {
        // 非本地书：书源菜单
        assertTrue(
            YingzhouReadMenuLayout.shouldShowActionBar(true, false, false, false)
        )
        // 本地书但有云/自定义键
        assertTrue(
            YingzhouReadMenuLayout.shouldShowActionBar(true, true, true, false)
        )
        assertTrue(
            YingzhouReadMenuLayout.shouldShowActionBar(true, true, false, true)
        )
        // 用户关了附加栏：恒不显示
        assertFalse(
            YingzhouReadMenuLayout.shouldShowActionBar(false, false, true, true)
        )
    }

    @Test
    fun `progress percent clamps and is null when unknown`() {
        assertEquals(50, YingzhouReadMenuLayout.progressPercent(5, 10))
        assertEquals(100, YingzhouReadMenuLayout.progressPercent(99, 10))
        assertEquals(0, YingzhouReadMenuLayout.progressPercent(-1, 10))
        assertNull(YingzhouReadMenuLayout.progressPercent(0, 0))
    }
}
