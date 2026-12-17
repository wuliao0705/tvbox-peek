package dev.yingzhou.app.themes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeDetailTest {
    @Test fun copyAsNewNeverSameIdAtLimit() {
        val id = "a" + "b".repeat(63)
        val copy = ThemeDraft(id = id).copyAsNew()
        assertNotEquals(id, copy.id)
        assertTrue(copy.id.length <= 64)
    }
    @Test fun draftTrimsAndCoercesFont() {
        val json = ThemeDraft(name = "  我的主题  ", fontScale = 1.3f).toJson()
        val manifest = ThemeManifest.parse(json.toByteArray(Charsets.UTF_8))
        assertEquals("我的主题", manifest.name)
        assertTrue(manifest.fontScale <= 1.15f)
    }
    @Test fun contrastWarningsCoverSurface() {
        val draft = ThemeDraft(light = ThemeDraft.DEFAULT_LIGHT +
            mapOf("surface" to "#FFFFFF", "onSurface" to "#FEFEFE"))
        assertTrue(draft.contrastWarnings().any { it.contains("卡片") })
    }
    @Test fun builtinRefreshOnlyOnNewerVersion() {
        assertTrue(isNewerThemeVersion("1.2.0", "1.1.0"))
        assertTrue(isNewerThemeVersion("2.0.0", "1.9.9"))
        assertTrue(!isNewerThemeVersion("1.1.0", "1.1.0"))
        assertTrue(!isNewerThemeVersion("1.0.9", "1.1.0"))
    }
    @Test fun builtinRefreshOnlyOnNewerVersion() {
        assertTrue(isNewerThemeVersion("1.2.0", "1.1.0"))
        assertTrue(isNewerThemeVersion("2.0.0", "1.9.9"))
        assertTrue(!isNewerThemeVersion("1.1.0", "1.1.0"))
        assertTrue(!isNewerThemeVersion("1.0.9", "1.1.0"))
    }
    @Test fun colorsEncodeDeterministicAndDecodeCapped() {
        val map = mapOf("surface" to 0xFF112233L, "primary" to 0xFF445566L)
        assertEquals(ThemeColors.encode(map), ThemeColors.encode(map.toList().reversed().toMap()))
        assertTrue(ThemeColors.decode("x".repeat(9000)).isEmpty())
    }
}
