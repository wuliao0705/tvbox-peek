package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** MPV 错误映射/软解重试/崩溃隔离规则（与 IJK 同口径的纯逻辑部分）。 */
class MpvKernelRulesTest {
    @Test fun endFileErrorsMapByLayer() {
        assertEquals("ERROR_CODE_AUDIO_TRACK_INIT_FAILED",
            MpvErrorRules.map(-14).errorCodeName)
        assertEquals("ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED",
            MpvErrorRules.map(-15).errorCodeName)
        assertEquals("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
            MpvErrorRules.map(-17).errorCodeName)
        assertEquals("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED",
            MpvErrorRules.map(-18).errorCodeName)
        assertEquals("ERROR_CODE_IO_FILE_NOT_FOUND",
            MpvErrorRules.map(-16).errorCodeName)
        // 加载失败含义含糊，保留进回退链的旧行为。
        assertEquals("ERROR_CODE_DECODER_INIT_FAILED",
            MpvErrorRules.map(-13).errorCodeName)
        assertEquals("ERROR_CODE_DECODER_INIT_FAILED",
            MpvErrorRules.map(0).errorCodeName)
    }

    @Test fun mappedErrorsEnterKernelFallbackChain() {
        // 容器/输出/解码类必须进回退链换核；文件不存在不进（换核无用）。
        for (code in listOf(-13, -14, -15, -17, -18)) {
            assertTrue(code.toString(),
                KernelFallbackRules.isKernelClassError(MpvErrorRules.map(code).errorCodeName))
        }
        assertFalse(KernelFallbackRules.isKernelClassError(
            MpvErrorRules.map(-16).errorCodeName))
    }

    @Test fun softRetryOnlyOnceAndOnlyForDecoderLayer() {
        val vo = MpvErrorRules.map(-15)
        assertTrue(MpvErrorRules.shouldSoftRetry(vo, hardwareDecoding = true, softRetried = false))
        assertFalse(MpvErrorRules.shouldSoftRetry(vo, hardwareDecoding = true, softRetried = true))
        assertFalse(MpvErrorRules.shouldSoftRetry(vo, hardwareDecoding = false, softRetried = false))
        // 容器不认软解重试无益，直接换核。
        assertFalse(MpvErrorRules.shouldSoftRetry(
            MpvErrorRules.map(-17), hardwareDecoding = true, softRetried = false))
    }

    @Test fun nativeCrashGuardRulesSharedByIjkAndMpv() {
        // 两核共用同一套隔离规则（各自 prefs 落盘），旧名别名单源。
        assertEquals(NativeCrashGuardRules.LEVEL_KERNEL_QUARANTINE,
            IjkCrashGuardRules.LEVEL_KERNEL_QUARANTINE)
        val hw = NativeCrashGuardRules.promotedLevel(
            NativeCrashGuardRules.LEVEL_NONE, crashedHardwareDecoding = true)
        assertFalse(NativeCrashGuardRules.allowsHardware(hw))
        assertFalse(NativeCrashGuardRules.kernelQuarantined(hw))
        val soft = NativeCrashGuardRules.promotedLevel(hw, crashedHardwareDecoding = false)
        assertTrue(NativeCrashGuardRules.kernelQuarantined(soft))
    }

    @Test fun mpvWatchdogUsesSameBoundedTimeoutsAsIjk() {
        // MPV 无 FILE_LOADED：prepare 超时先软解重试一档，再失败上抛。
        val soft = KernelWatchdogRules.decide(
            live = false, playWhenReady = true, prepared = false, firstFrame = false,
            buffering = true, hasSurface = true,
            prepareElapsedMs = KernelWatchdogRules.PREPARE_TIMEOUT_MS,
            sincePreparedMs = 0, bufferingElapsedMs = 0, positionAdvancing = false,
            hardwareDecoding = true, softRetried = false, softAttempt = false)
        assertEquals(KernelWatchdogRules.Action.SOFT_RETRY, soft.action)
        val fail = KernelWatchdogRules.decide(
            live = false, playWhenReady = true, prepared = false, firstFrame = false,
            buffering = true, hasSurface = true,
            prepareElapsedMs = KernelWatchdogRules.SOFT_PREPARE_TIMEOUT_MS,
            sincePreparedMs = 0, bufferingElapsedMs = 0, positionAdvancing = false,
            hardwareDecoding = false, softRetried = true, softAttempt = true)
        assertEquals(KernelWatchdogRules.Action.FAIL, fail.action)
        assertEquals(KernelWatchdogRules.Reason.PREPARE_TIMEOUT, fail.reason)
    }
}
