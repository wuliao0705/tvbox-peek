package dev.yingzhou.app.data

/**
 * 直播同频道多源健康分与故障切换规则（2026-12-21 续学轮 Top3，
 * 学 VesperTV/ProIPTV 的 backup copy 与 equal-channel failover，只学思路自研）。
 *
 * 公开免费直播源的问题不是没频道，是同频道多线路质量不一、临时失效。
 * 健康分只用本机实测（成功率/首帧/缓冲），不后台扫源耗电耗流量。
 * 纯逻辑，可单测；播放与切换动作由调用方执行。
 */
object LiveChannelHealthRules {

    data class LineStats(
        val lineId: String,
        /** 最近窗口内尝试次数。 */
        val attempts: Int,
        /** 最近窗口内成功出画次数。 */
        val successes: Int,
        /** 首帧耗时中位数 ms，未知为 null。 */
        val medianFirstFrameMs: Long? = null,
        /** 最近窗口内缓冲事件次数。 */
        val bufferEvents: Int = 0,
        /** 最近一次成功距今 ms，未知为 null。 */
        val lastSuccessAgoMs: Long? = null,
        /** 用户固定此线路：排序时置顶，自动切换不离开（除非彻底失败）。 */
        val pinned: Boolean = false,
    )

    /** 健康分 0..100：成功率为主，首帧与缓冲扣分，久未成功衰减。无样本给中性 50。 */
    fun score(stats: LineStats): Int {
        if (stats.attempts <= 0) return 50
        val successRate = stats.successes.toFloat() / stats.attempts.coerceAtLeast(1)
        var value = successRate * 80f
        val firstFrame = stats.medianFirstFrameMs
        value += when {
            firstFrame == null -> 5f
            firstFrame <= 1_000L -> 15f
            firstFrame <= 2_500L -> 10f
            firstFrame <= 5_000L -> 5f
            else -> 0f
        }
        value -= (stats.bufferEvents.coerceAtMost(10)) * 1.5f
        val ago = stats.lastSuccessAgoMs
        if (ago != null && ago > 7L * 24 * 3600 * 1000) value -= 10f
        return value.toInt().coerceIn(0, 100)
    }

    /** 线路排序：固定优先，其余按健康分降序，同分保持原序（稳定排序）。 */
    fun rank(lines: List<LineStats>): List<LineStats> =
        lines.sortedWith(compareByDescending<LineStats> { it.pinned }.thenByDescending { score(it) })

    /**
     * 是否触发自动切换：播放失败立即切；缓冲超过 8 秒切；
     * 60 秒内已切 3 次则停手，避免在坏线路间来回跳并掩盖网络问题。
     */
    fun shouldFailover(
        playbackFailed: Boolean,
        bufferingMs: Long,
        switchesInLastMinute: Int,
        currentPinned: Boolean = false,
    ): Boolean {
        if (switchesInLastMinute >= 3) return false
        if (playbackFailed) return true
        if (currentPinned) return false
        return bufferingMs > 8_000L
    }

    /** 下一条候选线路：排序后第一条非当前线路，无候选回 null。 */
    fun nextLine(lines: List<LineStats>, currentLineId: String): LineStats? =
        rank(lines).firstOrNull { it.lineId != currentLineId }
}
