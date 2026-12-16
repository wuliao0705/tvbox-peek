package dev.yingzhou.app.themes

import org.junit.Assert.*
import org.junit.Test

class ThemeDraftTest {
    @Test fun defaultDraftValidates() {
        assertNull(ThemeDraft().validate())
    }

    @Test fun draftRoundTripsThroughManifest() {
        val draft = ThemeDraft(name = "霓虹夜", id = "neon-night", gridColumns = 4, radiusDp = 18)
        val manifest = ThemeManifest.parse(draft.toJson().toByteArray())
        assertEquals("霓虹夜", manifest.name)
        val back = ThemeDraft.fromManifest(manifest)
        assertEquals(4, back.gridColumns)
        assertEquals(18, back.radiusDp)
        assertNull(back.validate())
    }

    @Test fun badIdRejected() {
        assertNotNull(ThemeDraft(id = "Bad ID!").validate())
    }

    @Test fun contrastRatioBlackWhite() {
        assertEquals(21.0, ThemeDraft.contrastRatio("#000000", "#FFFFFF"), 0.1)
        assertEquals(1.0, ThemeDraft.contrastRatio("#123456", "#123456"), 0.01)
    }

    @Test fun primaryChangeDerivesButtonAndContainer() {
        val draft = ThemeDraft().withColor(darkSet = false, role = "primary", hex = "#E11D48")
        assertEquals("#E11D48", draft.light["primary"])
        assertTrue(ThemeDraft.contrastRatio(draft.light.getValue("onPrimary"), "#E11D48") >= 3.0)
        assertNotEquals(ThemeDraft.DEFAULT_LIGHT["primaryContainer"], draft.light["primaryContainer"])
        assertNull(draft.validate())
    }

    @Test fun textChangeDerivesSurfaceInk() {
        val draft = ThemeDraft().withColor(darkSet = true, role = "onBackground", hex = "#FFE9A8")
        assertEquals("#FFE9A8", draft.dark["onSurface"])
        assertNotEquals(ThemeDraft.DEFAULT_DARK["onSurfaceVariant"], draft.dark["onSurfaceVariant"])
        assertNull(draft.validate())
    }

    @Test fun copyAsNewRenamesWithoutBreakingId() {
        val copy = ThemeDraft(id = "studio.mist", name = "雾江归帆").copyAsNew()
        assertEquals("studio.mist-copy", copy.id)
        assertEquals("雾江归帆 副本", copy.name)
        assertNull(copy.validate())
        assertEquals("studio.mist-copy", copy.copyAsNew().id)
    }

    @Test fun fontScaleReachesHomeSpec() {
        val manifest = ThemeManifest.parse(ThemeDraft(fontScale = 1.1f).toJson().toByteArray())
        assertEquals(1.1f, manifest.fontScale, 0.001f)
        assertEquals(1.1f, manifest.home.fontScale, 0.001f)
    }

    @Test fun versionToneBorderSurviveRoundTrip() {
        val draft = ThemeDraft(version = "2.3.4", tone = "ice", borderWidthDp = 0.8f)
        val manifest = ThemeManifest.parse(draft.toJson().toByteArray())
        assertEquals("2.3.4", manifest.version)
        assertEquals("ice", manifest.home.tone)
        assertEquals(0.8f, manifest.home.borderWidthDp, 0.001f)
        val back = ThemeDraft.fromManifest(manifest)
        assertEquals("2.3.4", back.version)
        assertEquals("ice", back.tone)
        assertEquals(0.8f, back.borderWidthDp, 0.001f)
        assertNull(back.validate())
    }

    @Test fun lowContrastWarns() {
        val draft = ThemeDraft(light = ThemeDraft.DEFAULT_LIGHT +
            ("background" to "#FFFFFF") + ("onBackground" to "#EEEEEE"))
        assertTrue(draft.contrastWarnings().any { "浅色" in it })
    }
}
