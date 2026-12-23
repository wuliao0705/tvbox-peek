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
    fun `progress label shows real position without repeating chapter name`() {
        assertEquals("1/101 · 0%", YingzhouReadMenuLayout.progressLabel(0, 100))
        assertEquals("51/101 · 50%", YingzhouReadMenuLayout.progressLabel(50, 100))
        assertEquals("101/101 · 100%", YingzhouReadMenuLayout.progressLabel(999, 100))
        assertEquals("1/1", YingzhouReadMenuLayout.progressLabel(0, 0))
        assertNull(YingzhouReadMenuLayout.progressLabel(0, -1))
    }

    @Test
    fun `default bottom buttons stay slimmed three plus three`() {
        val layout = ReadMenuButtonConfig.defaultLayout()
        assertEquals(
            listOf(
                ReadMenuButtonConfig.Builtin.CATALOG,
                ReadMenuButtonConfig.Builtin.SEARCH,
                ReadMenuButtonConfig.Builtin.READ_ALOUD
            ),
            layout.firstRow.map { it.id }
        )
        assertEquals(
            listOf(
                ReadMenuButtonConfig.Builtin.READ_STYLE,
                ReadMenuButtonConfig.Builtin.NIGHT_THEME,
                ReadMenuButtonConfig.Builtin.SETTING
            ),
            layout.secondRow.map { it.id }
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
