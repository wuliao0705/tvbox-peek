package dev.yingzhou.app.player.advanced

import java.util.Locale

// 作者：无聊
// 播放数据健康口径（2026-12-25 功能升级）：缓冲健康只认真实
// bufferedPosition/position/duration 与播放状态，不拿码率猜网速；
// 网速只认内核带宽估计（Media3 DefaultBandwidthMeter），
// IJK/MPV 不提供就明说，不编数字。纯逻辑可单测。
object PlaybackHealthRules {

    // 与 Media3 Player.STATE_* 同值，避免纯规则层依赖播放器实例。
    const val STATE_IDLE = 1
    const val STATE_BUFFERING = 2
    const val STATE_READY = 3
    const val STATE_ENDED = 4

    /** 当前位置前方已缓冲毫秒；时长已知时不越过片尾，未知（直播）原样钳非负。 */
    fun bufferedAheadMs(bufferedPositionMs: Long, positionMs: Long,
        durationMs: Long): Long {
        val ahead = (bufferedPositionMs - positionMs.coerceAtLeast(0L))
            .coerceAtLeast(0L)
        return if (durationMs > 0L)
            ahead.coerceAtMost((durationMs - positionMs.coerceAtLeast(0L))
                .coerceAtLeast(0L))
        else ahead
    }

    fun aheadLabel(aheadMs: Long): String {
        val seconds = aheadMs.coerceAtLeast(0L) / 1000L
        return if (seconds >= 60L) "${seconds / 60L} 分 ${seconds % 60L} 秒"
            else "$seconds 秒"
    }

    /**
     * 缓冲健康一行：缓冲中直说在等数据；READY 按前方余量分档
     * （≥15 秒健康 / ≥5 秒正常 / >0 偏低 / 0 无余量）；
     * 已播完/未就绪不套健康档。
     */
    fun healthLabel(playbackState: Int, aheadMs: Long): String = when {
        playbackState == STATE_ENDED -> "已播完"
        playbackState == STATE_BUFFERING ->
            "缓冲中 · 前方已缓冲 ${aheadLabel(aheadMs)}"
        playbackState != STATE_READY -> "尚未就绪"
        aheadMs >= 15_000L -> "健康 · 前方 ${aheadLabel(aheadMs)}"
        aheadMs >= 5_000L -> "正常 · 前方 ${aheadLabel(aheadMs)}"
        aheadMs > 0L -> "偏低 · 前方仅 ${aheadLabel(aheadMs)}"
        else -> "无缓冲余量 · 网络波动即卡"
    }

    /** 网速估计文案：null=该内核不提供，<=0=还没测得，都明说不编。 */
    fun bandwidthLabel(bitsPerSecond: Long?): String = when {
        bitsPerSecond == null -> "该内核不提供网速估计"
        bitsPerSecond <= 0L -> "尚未测得"
        bitsPerSecond >= 1_000_000L ->
            String.format(Locale.ROOT, "约 %.1f Mbps", bitsPerSecond / 1_000_000.0)
        else -> "约 ${bitsPerSecond / 1000L} kbps"
    }
}
