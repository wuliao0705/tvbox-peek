package dev.yingzhou.app

import dev.yingzhou.app.ui.BackdropScaleRules
import dev.yingzhou.app.ui.live.LivePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 优化56 路C 启动滚动：氛围底降采样尺寸 + 直播预置分桶纯逻辑锁定。
 * 组合期 remember/key/叠层合并属绘制行为，靠真机帧时间与过绘制核对，
 * 不在此伪造断言。
 */
class PerfRouteCTest {

    @Test fun backdropSmallScreenUnchanged() {
        assertEquals(720 to 1280, BackdropScaleRules.renderSize(720, 1280))
        assertEquals(800 to 600, BackdropScaleRules.renderSize(800, 600))
        assertEquals(1f, BackdropScaleRules.scaleOf(720, 1280), 0.0001f)
    }

    @Test fun backdropFullHdDownscaled() {
        // 1080×2400 长边封顶 1280：576×1280，像素量约降到 1/3.5。
        assertEquals(576 to 1280, BackdropScaleRules.renderSize(1080, 2400))
        val (rw, rh) = BackdropScaleRules.renderSize(1440, 3200)
        assertEquals(1280, maxOf(rw, rh))
        assertTrue(rw.toLong() * rh < 1440L * 3200 / 3)
    }

    @Test fun backdropLandscapeAndDegenerate() {
        assertEquals(1280 to 576, BackdropScaleRules.renderSize(2400, 1080))
        assertEquals(0 to 0, BackdropScaleRules.renderSize(0, 2400))
        assertEquals(0 to 0, BackdropScaleRules.renderSize(1080, 0))
        assertEquals(0 to 0, BackdropScaleRules.renderSize(-1, -1))
        // 极端长条短边不归零。
        val (rw, rh) = BackdropScaleRules.renderSize(10, 10000)
        assertTrue(rw >= 1 && rh == 1280)
    }

    @Test fun backdropScaleMatchesRenderSize() {
        val scale = BackdropScaleRules.scaleOf(1080, 2400)
        assertEquals(1280f / 2400f, scale, 0.0001f)
        assertEquals(1f, BackdropScaleRules.scaleOf(0, 0), 0.0001f)
    }

    @Test fun livePresetsByGroupMatchesFilter() {
        // 分桶与旧 filter 口径逐组等价，且覆盖全部预置不丢不重。
        for (group in LivePresets.groups) {
            assertEquals(
                LivePresets.all.filter { it.group == group },
                LivePresets.byGroup[group].orEmpty(),
            )
        }
        assertEquals(
            LivePresets.all.size,
            LivePresets.byGroup.values.sumOf { it.size },
        )
        assertTrue(LivePresets.byGroup.keys.all { it in LivePresets.groups })
    }
}
