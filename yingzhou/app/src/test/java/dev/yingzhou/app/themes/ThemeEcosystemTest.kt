package dev.yingzhou.app.themes

import org.junit.Assert.*
import org.junit.Test

// 路5 主题生态：示例主题合法/预检/校验和/导出文件名（写好不运行，随打包跑）。
class ThemeEcosystemTest {
    @Test fun exampleThemeParsesAndPacks() {
        val manifest = ThemeManifest.parse(
            ThemeEcosystem.exampleJson().toByteArray(Charsets.UTF_8))
        assertEquals("yingzhou.example-starter", manifest.id)
        assertTrue(manifest.author.isNotBlank())
        val pack = ThemeEcosystem.examplePackBytes()
        val report = ThemeEcosystem.preflight(pack)
        assertTrue(report.summary(), report.ok)
        assertEquals(manifest.id, report.manifest?.id)
        assertTrue(ThemeEcosystem.verifyChecksum(pack, report.checksum))
        assertFalse(ThemeEcosystem.verifyChecksum(pack, "0".repeat(64)))
    }

    @Test fun preflightReportsErrorsAndWarnings() {
        val bad = ThemeEcosystem.preflight("not a theme".toByteArray())
        assertFalse(bad.ok)
        assertTrue(bad.errors.isNotEmpty())
        // 示例主题去掉作者/说明后应出警告但仍可导入。
        val draft = ThemeEcosystem.exampleDraft().copy(author = "", description = "")
        val report = ThemeEcosystem.preflight(draft.toJson().toByteArray(Charsets.UTF_8))
        assertTrue(report.summary(), report.ok)
        assertTrue(report.warnings.any { "署名" in it })
        assertTrue(report.warnings.any { "说明" in it })
    }

    @Test fun exportFileNameCarriesVersion() {
        val manifest = ThemeManifest.parse(
            ThemeEcosystem.exampleJson().toByteArray(Charsets.UTF_8))
        assertEquals("yingzhou.example-starter-1.0.0.yzpack",
            ThemeEcosystem.exportFileName(manifest))
    }
}
