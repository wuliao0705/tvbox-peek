package dev.yingzhou.app.music

// 作者：无聊
/**
 * 音乐睡眠定时（学 Spotify）：预设分钟数或「播完本曲」后暂停，
 * 到期前最后 30 秒渐弱音量（MusicDetailRules.sleepVolumeFactor）。
 * 纯逻辑可单测；计时与音量执行在 MusicPlayer（elapsedRealtime 口径，
 * 改系统墙钟不影响到期）。
 */
enum class MusicSleepMode { OFF, MINUTES, END_OF_TRACK }

object MusicSleepTimerRules {
    /** Spotify 式预设档（分钟）。 */
    val PRESET_MINUTES = listOf(5, 10, 15, 30, 45, 60)

    fun isPreset(minutes: Int): Boolean = minutes in PRESET_MINUTES

    /** 截止时刻（elapsedRealtime 毫秒）；非预设档返回 null，调用方拒绝设置。 */
    fun deadlineMs(nowElapsedMs: Long, minutes: Int): Long? =
        if (isPreset(minutes)) nowElapsedMs + minutes * 60_000L else null

    fun remainMs(deadlineElapsedMs: Long, nowElapsedMs: Long): Long =
        (deadlineElapsedMs - nowElapsedMs).coerceAtLeast(0L)

    fun expired(deadlineElapsedMs: Long, nowElapsedMs: Long): Boolean =
        deadlineElapsedMs > 0L && nowElapsedMs >= deadlineElapsedMs

    /**
     * 播完本曲模式的渐弱剩余：时长未知（<=0）返回 null 表示不渐弱，
     * 只在曲终暂停；已知时按距曲终毫秒走同一条 30 秒渐弱曲线。
     */
    fun endOfTrackRemainMs(positionMs: Long, durationMs: Long): Long? =
        if (durationMs <= 0L) null else (durationMs - positionMs).coerceAtLeast(0L)

    /** 剩余时长文案：m:ss，超一小时 h:mm:ss；负数按 0。 */
    fun formatRemain(remainMs: Long): String {
        val totalSec = (remainMs.coerceAtLeast(0L) + 999L) / 1000L
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** 状态文案（详情页/对话框共用）；OFF 返回空串，UI 不占位。 */
    fun label(mode: MusicSleepMode, remainMs: Long): String = when (mode) {
        MusicSleepMode.OFF -> ""
        MusicSleepMode.END_OF_TRACK -> "播完本曲后暂停"
        MusicSleepMode.MINUTES -> "睡眠定时剩 ${formatRemain(remainMs)}"
    }
}
