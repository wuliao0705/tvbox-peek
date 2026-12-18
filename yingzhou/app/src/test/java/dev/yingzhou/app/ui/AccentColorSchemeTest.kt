package dev.yingzhou.app.ui

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** 强调色全局令牌：外观页/首页重算配色必须与根主题同源覆盖。 */
class AccentColorSchemeTest {
    @Test fun violetOverridesPrimaryAndSelectionTokens() {
        val base = lightColorScheme(primary = Color(0xFF2563EB))
        val out = applyAccentColorScheme(base, "violet", dark = false)
        assertNotEquals(base.primary, out.primary)
        assertEquals(out.primary, out.tertiary)
        assertEquals(out.primary, out.surfaceTint)
        assertNotEquals(base.primaryContainer, out.primaryContainer)
    }

    @Test fun blankAccentKeepsTheme() {
        val base = lightColorScheme(primary = Color(0xFF2563EB))
        assertEquals(base, applyAccentColorScheme(base, "", dark = false))
    }
}
