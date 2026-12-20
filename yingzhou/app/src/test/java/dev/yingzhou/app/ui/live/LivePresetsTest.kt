package dev.yingzhou.app.ui.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePresetsTest {

    @Test fun presetsWellFormed() {
        assertEquals(26, LivePresets.all.size)
        assertEquals(LivePresets.all.size, LivePresets.all.map { it.url }.distinct().size)
        LivePresets.all.forEach { preset ->
            assertTrue(preset.url.startsWith("https://"))
            assertTrue(preset.channels > 0)
            assertTrue(preset.group in LivePresets.groups)
            assertTrue(preset.label.contains(preset.network))
        }
        // 海外组必须标需梯子，IPv6 组必须标 IPv6。
        LivePresets.all.filter { it.group == "海外" }
            .forEach { assertTrue(it.network.contains("需梯子")) }
        LivePresets.all.filter { it.group == "IPv6" }
            .forEach { assertTrue(it.network.contains("IPv6")) }
    }
}
