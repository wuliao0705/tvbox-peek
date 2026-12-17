package dev.yingzhou.app.player

// 作者：无聊
// 思路来源：多内核 IPTV 播放器（如 mytv-android，AGPL-3.0 只学调度思路不移植实现）。
// 本模块只做纯决策：选哪个内核、失败后重试/换核/停止；不含任何内核实现。

enum class KernelFailure { NETWORK_TIMEOUT, DECODE_ERROR, INIT_ERROR, AUTH_OR_PAID, NOT_FOUND, UNKNOWN }

data class KernelCandidate(
    val kernelId: String,
    val supportsLive: Boolean = true,
    val supportsSeek: Boolean = true,
    val priority: Int = 0,
)

sealed interface KernelDecision {
    data class Play(val kernelId: String, val resumeMs: Long) : KernelDecision
    data class RetrySame(val kernelId: String, val backoffMs: Long, val resumeMs: Long) : KernelDecision
    data class Stop(val reason: String) : KernelDecision
}

/**
 * 多内核播放决策（纯逻辑，可单测）。
 * 口径：鉴权/付费/404 直接停（换核绕不过也不该绕）；解码/初始化失败换下一个内核；
 * 网络超时同核有限重试带退避；总尝试有预算防循环；直播失败回直播点不套点播进度。
 */
object PlaybackKernelPolicy {
    const val MAX_ATTEMPTS = 4
    const val MAX_SAME_KERNEL_RETRIES = 2

    fun choose(
        candidates: List<KernelCandidate>,
        isLive: Boolean,
        resumeMs: Long = 0,
    ): KernelDecision {
        val usable = candidates.distinctBy { it.kernelId }
            .filter { !isLive || it.supportsLive }
            .sortedByDescending { it.priority }
        val first = usable.firstOrNull() ?: return KernelDecision.Stop("无可用播放内核")
        return KernelDecision.Play(first.kernelId, if (isLive) 0 else resumeMs.coerceAtLeast(0))
    }

    fun onFailure(
        candidates: List<KernelCandidate>,
        triedKernelIds: List<String>,
        failure: KernelFailure,
        isLive: Boolean,
        positionMs: Long,
        sameKernelRetries: Int = 0,
    ): KernelDecision {
        when (failure) {
            KernelFailure.AUTH_OR_PAID -> return KernelDecision.Stop("需登录或付费，停止播放")
            KernelFailure.NOT_FOUND -> return KernelDecision.Stop("资源不存在（404）")
            else -> Unit
        }
        if (triedKernelIds.size + sameKernelRetries >= MAX_ATTEMPTS) {
            return KernelDecision.Stop("已达尝试上限")
        }
        val current = triedKernelIds.lastOrNull()
        if (failure == KernelFailure.NETWORK_TIMEOUT && current != null &&
            sameKernelRetries < MAX_SAME_KERNEL_RETRIES
        ) {
            val backoff = 1_000L shl sameKernelRetries.coerceIn(0, 4) // 1s, 2s，防负数移位
            return KernelDecision.RetrySame(current, backoff, if (isLive) 0 else positionMs.coerceAtLeast(0))
        }
        val next = candidates
            .filter { (!isLive || it.supportsLive) && it.kernelId !in triedKernelIds }
            .sortedByDescending { it.priority }
            .firstOrNull() ?: return KernelDecision.Stop("所有内核均已尝试")
        val resume = when {
            isLive -> 0L
            next.supportsSeek -> positionMs.coerceAtLeast(0)
            else -> 0L
        }
        return KernelDecision.Play(next.kernelId, resume)
    }

    /** HTTP 状态码归类失败原因。 */
    fun classifyHttp(code: Int): KernelFailure = when (code) {
        401, 403 -> KernelFailure.AUTH_OR_PAID
        404, 410 -> KernelFailure.NOT_FOUND
        408, 504 -> KernelFailure.NETWORK_TIMEOUT
        429 -> KernelFailure.NETWORK_TIMEOUT // 限流退避重试，不换核硬撞
        in 500..599 -> KernelFailure.NETWORK_TIMEOUT
        else -> KernelFailure.UNKNOWN
    }
}
