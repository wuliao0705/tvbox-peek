package dev.yingzhou.app.player

import dev.yingzhou.app.player.kernel.BufferPreset
import dev.yingzhou.app.player.kernel.DecoderMode
import dev.yingzhou.app.player.kernel.ScenePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScenePresetsTest {
    @Test fun exactCombinationMatchesPreset() {
        assertEquals("均衡推荐", ScenePresets.match(
            DecoderMode.AUTO, BufferPreset.BALANCED, true, true)?.name)
        assertEquals("弱网稳定", ScenePresets.match(
            DecoderMode.AUTO, BufferPreset.STABLE, true, true)?.name)
        assertEquals("快速起播", ScenePresets.match(
            DecoderMode.HARDWARE, BufferPreset.QUICK, true, true)?.name)
    }

    @Test fun manualChangeBecomesCustomCombination() {
        // 套用后手动改缓冲：不再命中任何预设，界面应显示自定义组合。
        assertNull(ScenePresets.match(DecoderMode.AUTO, BufferPreset.QUICK, true, true))
        // 关掉自动换源或去广告同样脱离预设。
        assertNull(ScenePresets.match(DecoderMode.AUTO, BufferPreset.BALANCED, false, true))
        assertNull(ScenePresets.match(DecoderMode.AUTO, BufferPreset.BALANCED, true, false))
        // 软解组合从不属于预设。
        assertNull(ScenePresets.match(DecoderMode.SOFTWARE, BufferPreset.BALANCED, true, true))
    }
}
