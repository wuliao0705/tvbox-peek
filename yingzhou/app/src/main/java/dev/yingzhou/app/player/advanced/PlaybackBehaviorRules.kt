package dev.yingzhou.app.player.advanced

import java.security.MessageDigest
import java.nio.ByteBuffer

enum class PlaybackOrder(val label: String) {
    SEQUENTIAL("顺序下一集"), PAUSE_AT_END("播完暂停"), REPEAT_ONE("单集循环")
}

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
