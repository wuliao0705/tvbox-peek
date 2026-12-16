package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
class DanmakuPresetsTest {
    @Test fun allPresetsNormalize() {
        assertEquals(DanmakuPresets.ALL.size, DanmakuPresets.valid().size)
        DanmakuPresets.ALL.forEach { preset ->
            assertTrue(preset.name, DanmuApi.normalizeBase(preset.base).isNotBlank())
            assertTrue(preset.name, DanmakuConfigs.probeUrl(preset.base).contains("/api/v2/search/anime"))
        }
    }

    @Test fun presetsUniqueAndSelfHostOptionsPresent() {
        assertEquals(DanmakuPresets.ALL.size, DanmakuPresets.ALL.map { it.base }.distinct().size)
        assertTrue(DanmakuPresets.ALL.any { it.base == "https://api.danmu.icu" })
        assertTrue(DanmakuPresets.ALL.any { it.base.startsWith("http://127.0.0.1:9321") })
        assertTrue(DanmakuPresets.GITHUB_REPO.contains("huangxd-/danmu_api"))
        assertTrue(DanmakuPresets.DOCKER_CMD.contains("logvar/danmu-api"))
    }

    @Test fun tutorialCoversChoicesDeployAndFormat() {
        val text = DanmakuPresets.TUTORIAL.joinToString(" ") { it.first + it.second }
        listOf("公共实例", "Vercel", "Cloudflare", "Docker", "TOKEN", "探活").forEach {
            assertTrue(it, text.contains(it))
        }
    }
}
