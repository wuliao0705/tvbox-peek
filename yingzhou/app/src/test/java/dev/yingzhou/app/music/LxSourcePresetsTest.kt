package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 作者：无聊
class LxSourcePresetsTest {
    @Test fun builtinPresetsValidAndUnique() {
        assertEquals(LxSourcePresets.ALL.size, LxSourcePresets.valid().size)
        assertEquals(LxSourcePresets.ALL.size, LxSourcePresets.ALL.map { it.slug }.distinct().size)
        assertTrue(LxSourcePresets.ALL.size >= 10)
    }

    @Test fun candidatesRawFirstAndMirrorFirst() {
        val preset = LxSourcePresets.ALL.first()
        assertTrue(preset.candidates().first().startsWith("https://raw.githubusercontent.com/"))
        assertTrue(preset.candidates(preferMirror = true).first().contains("gh-proxy"))
        assertTrue(preset.candidates().all { it.endsWith("/latest.js") })
    }
}
