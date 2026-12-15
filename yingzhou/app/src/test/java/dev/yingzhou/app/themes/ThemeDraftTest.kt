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

    @Test fun lowContrastWarns() {
        val draft = ThemeDraft(light = ThemeDraft.DEFAULT_LIGHT +
            ("background" to "#FFFFFF") + ("onBackground" to "#EEEEEE"))
        assertTrue(draft.contrastWarnings().any { "浅色" in it })
    }
}
