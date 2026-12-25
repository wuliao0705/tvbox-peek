package dev.yingzhou.app.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltinThemesTest {
    @Test fun sixBuiltinThemesParseAndAreNotRetired() {
        val manifests = BuiltinThemes.manifests()
        assertEquals(6, manifests.size)
        assertEquals(6, manifests.map { it.id }.toSet().size)
        assertEquals(6, manifests.map { it.name }.toSet().size)
        manifests.forEach { theme ->
            assertTrue(theme.id, BuiltinThemes.isBuiltin(theme.id))
            assertFalse(theme.id, BuiltinThemeRetirement.isRetired(theme.id, theme.name))
            assertEquals(theme.name, ThemeManifest.roles, theme.light.keys)
            assertEquals(theme.name, ThemeManifest.roles, theme.dark.keys)
        }
    }

    @Test fun builtinNightBackgroundsAreNotBlueDominant() {
        // 哥哥 2026-12-26：夜间整片发蓝难看。新内置夜间底色蓝通道
        // 不得明显压过红通道（紫藤是暖紫黑，蓝只许微超）。
        BuiltinThemes.manifests().forEach { theme ->
            val bg = theme.dark.getValue("background")
            val r = (bg shr 16 and 0xff).toInt()
            val b = (bg and 0xff).toInt()
            assertTrue("${theme.name} 夜间底色发蓝 r=$r b=$b", b - r <= 14)
        }
    }

    @Test fun builtinPalettesPassContrastAudit() {
        BuiltinThemes.manifests().forEach { theme ->
            assertTrue("${theme.name} 浅色对比 ${ThemePaletteResolver.audit(theme.light)}",
                ThemePaletteResolver.audit(theme.light).isEmpty())
            assertTrue("${theme.name} 深色对比 ${ThemePaletteResolver.audit(theme.dark)}",
                ThemePaletteResolver.audit(theme.dark).isEmpty())
        }
    }
}
