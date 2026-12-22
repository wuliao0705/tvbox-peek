package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 优化23 稳定性：内核自动回退链有界、断网恢复判定不自作主张。 */
class KernelFallbackNetworkRecoveryTest {

    private val all = setOf("exo", "ijk", "mpv")

    @Test fun exoDecoderErrorFallsBackToIjkThenMpvThenStops() {
        val err = "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED"
        assertEquals("ijk", KernelFallbackRules.decide(err, "exo", "exo", false, emptySet(), all))
        // IJK 再失败（经回退到达）继续 MPV；三核都试过链尽头，不循环。
        assertEquals("mpv", KernelFallbackRules.decide(err, "ijk", "exo", true, setOf("exo", "ijk"), all))
        assertNull(KernelFallbackRules.decide(err, "mpv", "exo", true, all, all))
    }

    @Test fun preferredIjkFailureFallsBackToExo() {
        assertEquals("exo", KernelFallbackRules.decide(
            "ERROR_CODE_DECODER_INIT_FAILED", "ijk", "ijk", false, emptySet(), all))
    }

    @Test fun manualKernelFailureFallsBackToExo() {
        // 清单30：首选 exo、用户手动切到 ijk 后失败也给自动出路，
        // 先回 Exo，不再把用户停在手动核失败页（旧「尊重手动不切」废止）。
        assertEquals("exo", KernelFallbackRules.decide(
            "ERROR_CODE_DECODER_INIT_FAILED", "ijk", "exo", false, emptySet(), all))
        assertEquals("exo", KernelFallbackRules.decide(
            "ERROR_CODE_TIMEOUT", "mpv", "ijk", false, emptySet(), all))
    }

    @Test fun unavailableKernelsAreSkipped() {
        assertEquals("mpv", KernelFallbackRules.decide(
            "ERROR_CODE_DECODING_FAILED", "exo", "exo", false, emptySet(), setOf("exo", "mpv")))
        assertNull(KernelFallbackRules.decide(
            "ERROR_CODE_DECODING_FAILED", "exo", "exo", false, emptySet(), setOf("exo")))
    }

    @Test fun nonKernelErrorsNeverSwitchKernel() {
        for (err in listOf(
            "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            "ERROR_CODE_IO_BAD_HTTP_STATUS",
            "ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED",
            "ERROR_CODE_PARSING_CONTAINER_MALFORMED",
            "ERROR_CODE_UNSPECIFIED",
        )) {
            assertFalse(KernelFallbackRules.isKernelClassError(err))
            assertNull(KernelFallbackRules.decide(err, "exo", "exo", false, emptySet(), all))
        }
    }

    @Test fun networkErrorOnlineRetriesOnceThenHandsOff() {
        val err = "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT"
        assertEquals(NetworkRecoveryRules.Next.IMMEDIATE_RETRY,
            NetworkRecoveryRules.next(err, offline = false, immediateRetried = false))
        // 在线第二次仍失败多半源站问题，归播放页换线，不空等网络恢复。
        assertEquals(NetworkRecoveryRules.Next.NONE,
            NetworkRecoveryRules.next(err, offline = false, immediateRetried = true))
    }

    @Test fun networkErrorOfflineArmsRegain() {
        val err = "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED"
        assertEquals(NetworkRecoveryRules.Next.ARM_REGAIN,
            NetworkRecoveryRules.next(err, offline = true, immediateRetried = false))
        // 即时重试期间掉网：第二次错误确证离线，同样武装等恢复。
        assertEquals(NetworkRecoveryRules.Next.ARM_REGAIN,
            NetworkRecoveryRules.next(err, offline = true, immediateRetried = true))
        assertEquals(NetworkRecoveryRules.Next.NONE,
            NetworkRecoveryRules.next("ERROR_CODE_DECODING_FAILED", offline = true, immediateRetried = false))
    }

    @Test fun regainFireRequiresSameEpisodePlayingAndError() {
        fun fire(
            same: Boolean = true, playing: Boolean = true, error: Boolean = true,
            destroyed: Boolean = false, transitioning: Boolean = false, sleep: Boolean = false,
        ) = NetworkRecoveryRules.shouldFire(same, playing, error, destroyed, transitioning, sleep)
        assertTrue(fire())
        assertFalse(fire(same = false))      // 已切集
        assertFalse(fire(playing = false))   // 用户已暂停，不自己出声
        assertFalse(fire(error = false))     // 已手动重试成功
        assertFalse(fire(destroyed = true))
        assertFalse(fire(transitioning = true))
        assertFalse(fire(sleep = true))      // 定时暂停闩锁
    }
}
