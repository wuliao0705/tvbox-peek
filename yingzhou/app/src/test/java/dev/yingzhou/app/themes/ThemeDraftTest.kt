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

    // 21-B：detail/首页字号/壁纸参数以现有主题为底改时不被抹掉。
    @Test fun detailAndHomeScaleSurviveEditRoundTrip() {
        val source = ThemeDraft(detailJson = "{\"heroDim\":0.7,\"cardRadius\":18}",
            homeFontScale = 1.05f, fontScale = 0.95f, sourceHadWallpaper = true,
            wallpaperOpacity = 0.6f)
        val manifest = ThemeManifest.parse(source.toJson().toByteArray())
        assertEquals(0.7f, manifest.home.detail.n("heroDim"), 0.001f)
        assertEquals(1.05f, manifest.home.fontScale, 0.001f)
        assertEquals(0.95f, manifest.fontScale, 0.001f)
        val back = ThemeDraft.fromManifest(manifest)
        assertNotNull(back.detailJson)
        assertEquals(1.05f, back.effectiveHomeFontScale, 0.001f)
        assertNull(back.validate())
    }

    @Test fun fixContrastRaisesInkWithoutTouchingBackground() {
        val draft = ThemeDraft(light = ThemeDraft.DEFAULT_LIGHT +
            ("background" to "#FFFFFF") + ("onBackground" to "#EEEEEE"))
        val fixed = draft.fixContrast()
        assertEquals("#FFFFFF", fixed.light["background"])
        assertTrue(ThemeDraft.contrastRatio(
            fixed.light.getValue("onBackground"), "#FFFFFF") >= 4.5)
        assertTrue(fixed.contrastWarnings().none { "浅色正文" in it })
    }

    @Test fun deriveOtherModeKeepsHueFamily() {
        val draft = ThemeDraft().withColor(darkSet = false, role = "primary", hex = "#C2437B")
        val derived = draft.deriveOtherMode(fromDark = false)
        assertNotEquals(ThemeDraft.DEFAULT_DARK["primary"], derived.dark["primary"])
        assertEquals(12, derived.dark.size)
        assertNull(derived.validate())
        assertTrue(derived.contrastWarnings().none { "深色正文" in it })
    }

    @Test fun suggestedIdAlwaysLegal() {
        listOf("桃雾", "My Neon Night!", "", "123").forEach { name ->
            val id = ThemeDraft.suggestedId(name, 42)
            assertTrue(id, Regex("[a-z][a-z0-9._-]{2,63}").matches(id))
        }
    }

    // 21-B：cinema 轮播与 400dp 高度是默认布局真值，协议必须收下，
    // 否则导出当前配置的主题导入不回来。
    @Test fun cinemaHeroAndTallHeightImportable() {
        val draft = ThemeDraft(heroStyle = "cinema", heroHeightDp = 400)
        val manifest = ThemeManifest.parse(draft.toJson().toByteArray())
        assertEquals("cinema", manifest.home.heroStyle)
        assertEquals(400, manifest.home.heroHeightDp)
    }
}
