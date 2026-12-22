package dev.yingzhou.app

import dev.yingzhou.app.ui.imaging.CoverUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-12-23 卡顿审计 P0-3 共享层收敛值锁定：
 * 图片并发与海报预取上限防回退到旧值（64/16、18 张）。
 * crossfade 默认关与卡面实色属绘制行为，靠验包/真机过绘制核对，
 * 不在此伪造断言。
 */
class PerfSharedRulesTest {

    @Test fun imageConcurrencyStaysConverged() {
        assertEquals(32, YingzhouApp.IMAGE_MAX_REQUESTS)
        assertEquals(8, YingzhouApp.IMAGE_MAX_PER_HOST)
        assertEquals(5, YingzhouApp.IMAGE_MAX_PER_HOST_LOW_RAM)
        assertTrue(YingzhouApp.IMAGE_MAX_PER_HOST_LOW_RAM <
            YingzhouApp.IMAGE_MAX_PER_HOST)
        assertTrue(YingzhouApp.IMAGE_MAX_PER_HOST <
            YingzhouApp.IMAGE_MAX_REQUESTS)
    }

    @Test fun coverPrefetchLimitStaysSmall() {
        assertEquals(6, CoverUrl.PREFETCH_LIMIT)
    }
}
