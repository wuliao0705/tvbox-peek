package dev.yingzhou.app.data

/**
 * 继续观看语义（39 深研·影视批落地，学 Netflix/Jellyfin/Plex 的共同口径）：
 *
 * - 卡上给「还剩多久」而不是只给已看位置：用户决定点不点续播看的是剩余量
 *   （Netflix 继续观看行进度条、Jellyfin/Plex「26 mins left」式剩余标注）。
 * - 看完的条目不再挂续播入口：进度贴近结尾时续播只会播片尾几秒，
 *   Netflix 看完即离开继续观看行、Jellyfin Continue Watching 与 Next Up 分开
 *   （看完一集是「下一集」语义，不是「继续这一集」）。映舟历史是合一列表，
 *   不删记录（历史仍可查、点卡进详情选下一集），只收起续播药丸并标「已看完」。
 * - 判定双条件防误杀：占比 ≥97% 直接算看完；或占比 ≥90% 且剩余 ≤90 秒
 *   （长片片尾字幕区）。短视频剩余 90 秒可能还有大半内容，占比条件挡住。
 * - 时长未知（直播/源没给 duration）不判看完、不编剩余，只回已看位置由调用方拼。
 */
object ContinueWatchingRules {

    /** 已看占比 0..1；时长未知回 0（不画假进度）。 */
    fun fraction(positionMs: Long, durationMs: Long): Float =
        if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    /** 剩余毫秒；时长未知或已越过结尾回 0。 */
    fun remainingMs(positionMs: Long, durationMs: Long): Long =
        if (durationMs > 0L) (durationMs - positionMs).coerceAtLeast(0L) else 0L

    fun isFinished(positionMs: Long, durationMs: Long): Boolean {
        if (positionMs <= 0L || durationMs <= 0L) return false
        val fraction = fraction(positionMs, durationMs)
        return fraction >= 0.97f ||
            (fraction >= 0.90f && remainingMs(positionMs, durationMs) <= 90_000L)
    }

    /** 是否还值得挂续播入口：有进度且没看完。 */
    fun canResume(positionMs: Long, durationMs: Long): Boolean =
        positionMs > 0L && !isFinished(positionMs, durationMs)

    /**
     * 卡上进度文案：看完→「已看完」；有剩余→「还剩 X」；
     * 没进度或时长未知回 null，调用方走原「已看至」口径，不编造。
     * 分钟向上取整：还剩 61 秒说 2 分钟比说 1 分钟诚实（不会点进去发现更久）。
     */
    fun remainingLabel(positionMs: Long, durationMs: Long): String? {
        if (positionMs <= 0L || durationMs <= 0L) return null
        if (isFinished(positionMs, durationMs)) return "已看完"
        val remaining = remainingMs(positionMs, durationMs)
        if (remaining < 60_000L) return "还剩不到 1 分钟"
        val minutes = (remaining + 59_999L) / 60_000L
        return if (minutes < 60L) "还剩 $minutes 分钟"
        else "还剩 ${minutes / 60} 小时 ${minutes % 60} 分钟"
    }
}
