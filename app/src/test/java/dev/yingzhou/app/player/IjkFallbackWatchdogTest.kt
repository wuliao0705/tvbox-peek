package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 清单30 IJK 回退：what/extra 分映射、看门狗超时处置、
 * 手动切核失败回 Exo、回退链第三跳可达。纯规则单测，
 * native 时序（等面/软解重试实跑）需真机验，不在此冒充。
 */
class IjkFallbackWatchdogTest {

    private val all = setOf("exo", "ijk", "mpv")

    // ---- onError 分映射 ----

    @Test fun ioAndTimeoutExtrasMapToNetworkNotDecoder() {
        val io = IjkErrorRules.map(1, -1004)
        assertEquals("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED", io.errorCodeName)
        assertEquals(IjkErrorRules.Category.NETWORK, io.category)
        assertFalse(io.softRetryEligible)
        assertTrue(NetworkRecoveryRules.isNetworkError(io.errorCodeName))

        val timeout = IjkErrorRules.map(1, -110)
        assertEquals("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", timeout.errorCodeName)
        assertTrue(NetworkRecoveryRules.isNetworkError(timeout.errorCodeName))

        // errno 连接重置同样归网络恢复，不误标解码、不软解重试。
        assertEquals("ERROR_CODE_IO_NETWORK_CONNECTION_FAILED",
            IjkErrorRules.map(1, -104).errorCodeName)
    }

    @Test fun httpExtrasMapToBadHttpStatus() {
        // FFmpeg AVERROR_HTTP_FORBIDDEN / NOT_FOUND（分片 403/404 指纹）。
        for (extra in listOf(-858797304, -875574520, -825242872)) {
            val mapped = IjkErrorRules.map(1, extra)
            assertEquals("ERROR_CODE_IO_BAD_HTTP_STATUS", mapped.errorCodeName)
            assertEquals(IjkErrorRules.Category.HTTP, mapped.category)
            assertFalse(mapped.softRetryEligible)
            // HTTP 类不进内核回退链，归换线恢复。
            assertFalse(KernelFallbackRules.isKernelClassError(mapped.errorCodeName))
        }
    }

    @Test fun containerAndUnsupportedExtrasEnterKernelFallback() {
        val malformed = IjkErrorRules.map(1, -1007)
        assertEquals("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED", malformed.errorCodeName)
        assertTrue(KernelFallbackRules.isKernelClassError(malformed.errorCodeName))
        assertFalse(malformed.softRetryEligible)

        val unsupported = IjkErrorRules.map(1, -1010)
        assertEquals("ERROR_CODE_DECODING_FORMAT_UNSUPPORTED", unsupported.errorCodeName)
        assertTrue(unsupported.softRetryEligible)

        // AVERROR_PROTOCOL_NOT_FOUND / DEMUXER_NOT_FOUND：老 FFmpeg 不认，
        // 换核可能解开。
        assertEquals("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
            IjkErrorRules.map(1, -1330794744).errorCodeName)
        assertEquals("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
            IjkErrorRules.map(1, -1296385272).errorCodeName)
    }

    @Test fun unknownAndServerDiedKeepKernelFallbackAndSoftRetry() {
        val unknown = IjkErrorRules.map(1, 0)
        assertEquals("ERROR_CODE_DECODER_INIT_FAILED", unknown.errorCodeName)
        assertTrue(unknown.softRetryEligible)

        val died = IjkErrorRules.map(100, 0)
        assertEquals("ERROR_CODE_DECODING_FAILED", died.errorCodeName)
        assertTrue(KernelFallbackRules.isKernelClassError(died.errorCodeName))

        // 未知 extra 不丢：仍进回退链，原文靠 trace 取证扩表。
        val other = IjkErrorRules.map(1, -424242)
        assertTrue(KernelFallbackRules.isKernelClassError(other.errorCodeName))
    }

    @Test fun softRetryLatchIsOneShotAndHardwareOnly() {
        val decoder = IjkErrorRules.map(1, -1010)
        assertTrue(IjkErrorRules.shouldSoftRetry(decoder, hardwareDecoding = true, softRetried = false))
        assertFalse(IjkErrorRules.shouldSoftRetry(decoder, hardwareDecoding = true, softRetried = true))
        assertFalse(IjkErrorRules.shouldSoftRetry(decoder, hardwareDecoding = false, softRetried = false))
        val network = IjkErrorRules.map(1, -1004)
        assertFalse(IjkErrorRules.shouldSoftRetry(network, hardwareDecoding = true, softRetried = false))
    }

    // ---- 看门狗 ----

    private fun watchdog(
        live: Boolean = false,
        playWhenReady: Boolean = true,
        prepared: Boolean = false,
        firstFrame: Boolean = false,
        buffering: Boolean = true,
        hasSurface: Boolean = true,
        prepareElapsedMs: Long = 0,
        sincePreparedMs: Long = 0,
        bufferingElapsedMs: Long = 0,
        positionAdvancing: Boolean = false,
        hardwareDecoding: Boolean = true,
        softRetried: Boolean = false,
        softAttempt: Boolean = false,
    ) = KernelWatchdogRules.decide(
        live, playWhenReady, prepared, firstFrame, buffering, hasSurface,
        prepareElapsedMs, sincePreparedMs, bufferingElapsedMs,
        positionAdvancing, hardwareDecoding, softRetried, softAttempt,
    )

    @Test fun prepareStuckWithoutErrorTimesOutToSoftRetryThenFail() {
        // 卡 prepare 无 onError：到时先软解重试一档。
        val first = watchdog(prepareElapsedMs = KernelWatchdogRules.PREPARE_TIMEOUT_MS)
        assertEquals(KernelWatchdogRules.Action.SOFT_RETRY, first.action)
        assertEquals(KernelWatchdogRules.Reason.PREPARE_TIMEOUT, first.reason)
        // 软解档再卡（更短超时）：上抛换核，不再重试。
        val second = watchdog(
            prepareElapsedMs = KernelWatchdogRules.SOFT_PREPARE_TIMEOUT_MS,
            hardwareDecoding = false, softRetried = true, softAttempt = true)
        assertEquals(KernelWatchdogRules.Action.FAIL, second.action)
        // 未到时不处置；直播档更短。
        assertEquals(KernelWatchdogRules.Action.NONE,
            watchdog(prepareElapsedMs = KernelWatchdogRules.PREPARE_TIMEOUT_MS - 1).action)
        assertEquals(KernelWatchdogRules.Action.SOFT_RETRY,
            watchdog(live = true,
                prepareElapsedMs = KernelWatchdogRules.LIVE_PREPARE_TIMEOUT_MS).action)
    }

    @Test fun blackScreenAfterPreparedTimesOutEvenWithAudioAdvancing() {
        // 有面、无首帧、声音在走（位置推进）：仍是黑屏，处置。
        val verdict = watchdog(
            prepared = true, buffering = false, positionAdvancing = true,
            sincePreparedMs = KernelWatchdogRules.FIRST_FRAME_TIMEOUT_MS)
        assertEquals(KernelWatchdogRules.Reason.NO_FIRST_FRAME, verdict.reason)
        assertEquals(KernelWatchdogRules.Action.SOFT_RETRY, verdict.action)
        // 无面且位置推进（后台听声/纯音频）：不误杀。
        assertEquals(KernelWatchdogRules.Action.NONE, watchdog(
            prepared = true, buffering = false, hasSurface = false,
            positionAdvancing = true,
            sincePreparedMs = KernelWatchdogRules.FIRST_FRAME_TIMEOUT_MS * 3).action)
        // 无面且位置不动：同样卡死，处置。
        assertEquals(KernelWatchdogRules.Action.SOFT_RETRY, watchdog(
            prepared = true, buffering = false, hasSurface = false,
            positionAdvancing = false,
            sincePreparedMs = KernelWatchdogRules.FIRST_FRAME_TIMEOUT_MS).action)
    }

    @Test fun bufferingStallAfterFirstFrameFailsWithoutSoftRetry() {
        val verdict = watchdog(
            prepared = true, firstFrame = true,
            bufferingElapsedMs = KernelWatchdogRules.BUFFERING_STALL_MS)
        assertEquals(KernelWatchdogRules.Reason.BUFFERING_STALL, verdict.reason)
        // 中途停滞多为网络：不软解重试，直接上抛换核/换线。
        assertEquals(KernelWatchdogRules.Action.FAIL, verdict.action)
        // 位置在推进的正常缓冲不处置。
        assertEquals(KernelWatchdogRules.Action.NONE, watchdog(
            prepared = true, firstFrame = true, positionAdvancing = true,
            bufferingElapsedMs = KernelWatchdogRules.BUFFERING_STALL_MS * 2).action)
        // 缓冲事件缺失（buffering=false）但位置停滞：兜底处置。
        assertEquals(KernelWatchdogRules.Action.FAIL, watchdog(
            prepared = true, firstFrame = true, buffering = false,
            bufferingElapsedMs = KernelWatchdogRules.BUFFERING_STALL_MS).action)
    }

    @Test fun pausedNeverFiresWatchdog() {
        assertEquals(KernelWatchdogRules.Action.NONE, watchdog(
            playWhenReady = false,
            prepareElapsedMs = KernelWatchdogRules.PREPARE_TIMEOUT_MS * 4).action)
        assertEquals(KernelWatchdogRules.Action.NONE, watchdog(
            playWhenReady = false, prepared = true,
            sincePreparedMs = KernelWatchdogRules.FIRST_FRAME_TIMEOUT_MS * 4).action)
    }

    @Test fun watchdogTimeoutErrorEntersKernelFallback() {
        // 看门狗上抛的 ERROR_CODE_TIMEOUT 必须进回退链，
        // 否则卡死转错误后仍停在失败页。
        assertTrue(KernelFallbackRules.isKernelClassError("ERROR_CODE_TIMEOUT"))
        assertEquals("exo", KernelFallbackRules.decide(
            "ERROR_CODE_TIMEOUT", "ijk", "ijk", false, emptySet(), all))
    }

    // ---- 手动切核出路与第三跳 ----

    @Test fun manualSwitchFailureAlwaysHasExoEscape() {
        // 手动切 IJK（首选 Exo）、杜比自动切 IJK、设置改回 Exo 但
        // 当前仍 IJK：三种首选≠当前都先回 Exo。
        for (preferred in listOf("exo", "mpv")) {
            assertEquals("exo", KernelFallbackRules.decide(
                "ERROR_CODE_DECODING_FAILED", "ijk", preferred, false, emptySet(), all))
        }
        assertEquals("exo", KernelFallbackRules.decide(
            "ERROR_CODE_TIMEOUT", "mpv", "exo", false, emptySet(), all))
        // Exo 不可用时退到另一个核，不停在失败页。
        assertEquals("mpv", KernelFallbackRules.decide(
            "ERROR_CODE_DECODING_FAILED", "ijk", "exo", false,
            emptySet(), setOf("ijk", "mpv")))
    }

    @Test fun thirdHopMpvReachableFromSecondHopFailure() {
        val err = "ERROR_CODE_DECODING_FORMAT_UNSUPPORTED"
        // 第一跳 Exo→IJK。
        assertEquals("ijk", KernelFallbackRules.decide(err, "exo", "exo", false, emptySet(), all))
        // 第二跳 IJK 在 rollback 期间失败：decide 直达第三跳 MPV
        // （Service 侧须在 rollback 期间也咨询 decide，见施工回报）。
        assertEquals("mpv", KernelFallbackRules.decide(
            err, "ijk", "exo", true, setOf("exo", "ijk"), all))
        // 另一条可达路径：rollback 恢复 Exo 后 Exo 再报错，
        // tried 已含 exo/ijk，同样直达 MPV，不循环回 IJK。
        assertEquals("mpv", KernelFallbackRules.decide(
            err, "exo", "exo", true, setOf("exo", "ijk"), all))
        // 三核都试过链尽头。
        assertNull(KernelFallbackRules.decide(err, "mpv", "exo", true, all, all))
    }

    @Test fun surfaceWaitIsBoundedAndShorterForLive() {
        assertTrue(KernelWatchdogRules.surfaceWaitMs(live = false) in 1..2_000)
        assertTrue(KernelWatchdogRules.surfaceWaitMs(live = true) <
            KernelWatchdogRules.surfaceWaitMs(live = false))
    }

    // ---- 原生崩溃隔离（0.16.43 真机 reason=5） ----

    @Test fun nativeCrashExitOnlyForNativeReasonOrFatalSignal() {
        assertTrue(IjkCrashGuardRules.isNativeCrashExit(5, 7))
        assertTrue(IjkCrashGuardRules.isNativeCrashExit(2, 11)) // SIGSEGV
        assertTrue(IjkCrashGuardRules.isNativeCrashExit(2, 7)) // SIGBUS
        // 用户杀进程/低内存回收/Java 崩溃不误判成 IJK 原生崩溃。
        assertFalse(IjkCrashGuardRules.isNativeCrashExit(11, 0))
        assertFalse(IjkCrashGuardRules.isNativeCrashExit(3, 0))
        assertFalse(IjkCrashGuardRules.isNativeCrashExit(4, 0))
        assertFalse(IjkCrashGuardRules.isNativeCrashExit(null, null))
    }

    @Test fun hardwareCrashQuarantinesHardwareSoftCrashQuarantinesKernel() {
        val hw = IjkCrashGuardRules.promotedLevel(
            IjkCrashGuardRules.LEVEL_NONE, crashedHardwareDecoding = true)
        assertEquals(IjkCrashGuardRules.LEVEL_HARDWARE_QUARANTINE, hw)
        assertFalse(IjkCrashGuardRules.allowsHardware(hw))
        assertFalse(IjkCrashGuardRules.kernelQuarantined(hw))
        val soft = IjkCrashGuardRules.promotedLevel(hw, crashedHardwareDecoding = false)
        assertEquals(IjkCrashGuardRules.LEVEL_KERNEL_QUARANTINE, soft)
        assertTrue(IjkCrashGuardRules.kernelQuarantined(soft))
        // 已隔离不因后续硬解标记降级。
        assertEquals(soft, IjkCrashGuardRules.promotedLevel(soft, true))
    }

    @Test fun quarantineExpiresOnVersionChangeOrAfterTtl() {
        val now = 1_000_000_000L
        assertEquals(IjkCrashGuardRules.LEVEL_KERNEL_QUARANTINE,
            IjkCrashGuardRules.effectiveLevel(2, 77, now, 77, now + 1000))
        assertEquals(IjkCrashGuardRules.LEVEL_NONE,
            IjkCrashGuardRules.effectiveLevel(2, 77, now, 78, now + 1000))
        assertEquals(IjkCrashGuardRules.LEVEL_NONE,
            IjkCrashGuardRules.effectiveLevel(2, 77, now, 77,
                now + IjkCrashGuardRules.QUARANTINE_TTL_MS + 1))
    }
}
