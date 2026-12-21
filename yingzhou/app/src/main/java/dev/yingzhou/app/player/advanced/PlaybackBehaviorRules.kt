package dev.yingzhou.app.player.advanced

import java.security.MessageDigest
import java.nio.ByteBuffer

enum class PlaybackOrder(val label: String) {
    SEQUENTIAL("顺序下一集"), PAUSE_AT_END("播完暂停"), REPEAT_ONE("单集循环")
}

/**
 * 视频定时关闭模式（学 MyDouyin「播完本集」+ 音乐版「播完本曲」口径）：
 * MINUTES 与 END_OF_EPISODE 互斥，后设的覆盖先设的；
 * END_OF_EPISODE 绑定设置时正在播的那一集，手动切到别的集即取消
 * （分钟定时是墙钟口径，手动切集不取消）。
 */
enum class SleepTimerMode { OFF, MINUTES, END_OF_EPISODE }

/** 本集播完（真播完 / 片尾跳过点 / 章节片尾，三路都汇入 advanceAtEnd）时的动作。 */
enum class EpisodeEndAction { GOODNIGHT_PAUSE, PAUSE, REPEAT_ONE, NEXT_EPISODE }

data class SkipSegments(val introSeconds: Int = 0, val outroSeconds: Int = 0) {
    fun normalized(): SkipSegments = copy(
        introSeconds = introSeconds.coerceIn(0, 3600),
        outroSeconds = outroSeconds.coerceIn(0, 3600),
    )
}

/** No Android dependencies. All positions/durations/deadlines are milliseconds. */
object PlaybackBehaviorRules {
    /** null means pause; the last episode never wraps in SEQUENTIAL mode. */
    fun nextIndex(order: PlaybackOrder, current: Int, total: Int): Int? {
        if (total <= 0 || current !in 0 until total) return null
        return when (order) {
            PlaybackOrder.PAUSE_AT_END -> null
            PlaybackOrder.REPEAT_ONE -> current
            PlaybackOrder.SEQUENTIAL -> (current + 1).takeIf { it < total }
        }
    }

    /** 顺序播放跳过无地址集，避免自动换集撞上空 token 反复失败。 */
    fun nextPlayableIndex(order: PlaybackOrder, current: Int, urls: List<String>): Int? =
        when (order) {
            PlaybackOrder.PAUSE_AT_END -> null
            PlaybackOrder.REPEAT_ONE -> current.takeIf { it in urls.indices }
            PlaybackOrder.SEQUENTIAL ->
                dev.yingzhou.app.player.PlaybackChainRules.stepPlayable(urls, current, 1)
        }

    /** Reject the entire skip configuration if it would remove > half or leave < 10 seconds.
     * Unknown/live/very short timelines are never skipped. The caller applies intro once
     * per accepted identity, so manually seeking back does not trap the user in a loop.
     */
    fun canApplySkip(duration: Long, skip: SkipSegments): Boolean {
        if (duration <= 10_000L) return false
        val safe = skip.normalized()
        val removed = (safe.introSeconds.toLong() + safe.outroSeconds) * 1000L
        return removed > 0L && removed <= duration / 2L && duration - removed >= 10_000L
    }

    fun shouldSkipIntro(position: Long, duration: Long, skip: SkipSegments): Boolean =
        position >= 0L && canApplySkip(duration, skip) &&
            skip.normalized().introSeconds > 0 && position < skip.normalized().introSeconds * 1000L

    fun outroReached(position: Long, duration: Long, skip: SkipSegments): Boolean =
        position >= 0L && canApplySkip(duration, skip) && skip.normalized().outroSeconds > 0 &&
            position >= duration - skip.normalized().outroSeconds * 1000L

    /** Both arguments must use the same monotonic clock (SystemClock.elapsedRealtime).
     * 0 is the disabled sentinel. This function has no side effects, including at expiry.
     */
    fun timerRemainingMs(deadline: Long, now: Long): Long =
        if (deadline <= 0L || now < 0L || deadline <= now) 0L else deadline - now

    fun timerDeadlineMs(now: Long, minutes: Int): Long? {
        if (now < 0L || minutes !in 1..720) return null
        val delta = minutes * 60_000L
        return if (now > Long.MAX_VALUE - delta) Long.MAX_VALUE else now + delta
    }

    fun timerRemainingLabel(deadline: Long, now: Long): String {
        val ms = timerRemainingMs(deadline, now)
        val seconds = ms / 1000L + if (ms % 1000L == 0L) 0L else 1L
        return "${seconds / 60L}:${(seconds % 60L).toString().padStart(2, '0')}"
    }

    /** 晚安淡出时长：到期 / 本集结束前最后 15 秒，声音与画面一起渐渐淡下去。 */
    const val GOODNIGHT_FADE_MS = 15_000L

    /**
     * 播完本集模式距本集结束的剩余毫秒；时长未知（直播 / 未就绪，<=0）
     * 返回 null 表示不淡出，只在真播完时停（与音乐版 endOfTrackRemainMs 同口径）。
     */
    fun endOfEpisodeRemainMs(positionMs: Long, durationMs: Long): Long? =
        if (durationMs <= 0L) null else (durationMs - positionMs.coerceAtLeast(0L)).coerceAtLeast(0L)

    /**
     * 晚安淡出进度 0..1：剩余 >= [GOODNIGHT_FADE_MS] 不淡（0），
     * 剩余 0 全淡（1），中间线性；剩余未知（null）不淡。
     * 拖回淡出区外剩余变大，进度自动回 0（声音 / 画面恢复）。
     */
    fun goodnightFade(remainMs: Long?): Float = when {
        remainMs == null || remainMs >= GOODNIGHT_FADE_MS -> 0f
        remainMs <= 0L -> 1f
        else -> 1f - remainMs.toFloat() / GOODNIGHT_FADE_MS.toFloat()
    }

    /** 淡出进度对应的音量系数：全淡静音，未淡原样；越界进度先钳制。 */
    fun goodnightVolumeFactor(fade: Float): Float = 1f - fade.coerceIn(0f, 1f)

    /**
     * 本集结束动作判定（自动下一集拦截点，纯函数可单测）：
     * 已设「播完本集」且结束的正是绑定的那一集时，无论播放顺序是
     * 顺序下一集还是单集循环，一律晚安暂停，绝不自动下一集 / 重播；
     * 绑定集对不上（手动切走后旧集迟到结束事件）按原播放顺序走。
     */
    fun episodeEndAction(order: PlaybackOrder, sleepMode: SleepTimerMode,
        boundEpisodeMatches: Boolean): EpisodeEndAction =
        if (sleepMode == SleepTimerMode.END_OF_EPISODE && boundEpisodeMatches)
            EpisodeEndAction.GOODNIGHT_PAUSE
        else when (order) {
            PlaybackOrder.PAUSE_AT_END -> EpisodeEndAction.PAUSE
            PlaybackOrder.REPEAT_ONE -> EpisodeEndAction.REPEAT_ONE
            PlaybackOrder.SEQUENTIAL -> EpisodeEndAction.NEXT_EPISODE
        }

    /** 功能面板 / 对话框共用的定时状态文案；deadline/now 须同一单调钟。 */
    fun sleepTimerLabel(mode: SleepTimerMode, deadline: Long, now: Long): String = when (mode) {
        SleepTimerMode.OFF -> "未设置"
        SleepTimerMode.END_OF_EPISODE -> "播完本集"
        SleepTimerMode.MINUTES ->
            if (timerRemainingMs(deadline, now) > 0L) timerRemainingLabel(deadline, now) else "未设置"
    }
}

/** Length-prefixed original source/vod identity avoids delimiter collisions.
 * Use original IDs, never resolved/playback/relay URLs. Only the SHA-256 key is persisted.
 */
object PlaybackPreferenceKeys {
    fun skipKey(sourceId: String, vodId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        listOf(sourceId, vodId).forEach { value ->
            val bytes = value.toByteArray(Charsets.UTF_8)
            digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
            digest.update(bytes)
        }
        return digest.digest().joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
    }
}
