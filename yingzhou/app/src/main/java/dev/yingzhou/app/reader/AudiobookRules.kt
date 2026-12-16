package dev.yingzhou.app.reader

// 作者：无聊

/**
 * 听书电台纯逻辑：播放队列状态机、睡眠定时、章节推进、断点续听。
 * 朗读引擎复用现有 ReaderSpeech（系统 TTS），这里只管队列与定时规则。
 */
enum class AudiobookState { IDLE, PLAYING, PAUSED, FINISHED }

data class AudiobookQueue(
    val bookKey: String,
    val chapterIndex: Int = 0,
    val chapterCount: Int = 0,
    /** 章内字符偏移（断点续听锚点）。 */
    val charOffset: Int = 0,
    val state: AudiobookState = AudiobookState.IDLE,
    /** 睡眠定时截止时间戳，0=未设。 */
    val sleepDeadlineMs: Long = 0L,
    val speed: Float = 1f,
) {
    fun normalized(): AudiobookQueue = copy(
        chapterIndex = if (chapterCount > 0) {
            chapterIndex.coerceIn(0, chapterCount - 1)
        } else chapterIndex.coerceAtLeast(0),
        charOffset = charOffset.coerceAtLeast(0),
        speed = if (speed.isFinite()) speed.coerceIn(0.5f, 3f) else 1f,
    )

    val hasNextChapter: Boolean
        get() = chapterCount <= 0 || chapterIndex + 1 < chapterCount
}

object AudiobookRules {

    /** 章节读完推进：有下一章进下一章并清偏移，没有则 FINISHED。 */
    fun onChapterFinished(q: AudiobookQueue): AudiobookQueue =
        if (q.hasNextChapter) {
            q.copy(
                chapterIndex = q.chapterIndex + 1, charOffset = 0,
                state = AudiobookState.PLAYING,
            )
        } else {
            q.copy(charOffset = 0, state = AudiobookState.FINISHED)
        }

    /** 设置睡眠定时（分钟，0=取消）。 */
    fun setSleepTimer(q: AudiobookQueue, minutes: Int, nowMs: Long): AudiobookQueue =
        q.copy(
            sleepDeadlineMs = if (minutes <= 0) 0L
            else nowMs + minutes.coerceAtMost(180) * 60_000L,
        )

    /** 睡眠定时是否到期（到期应暂停并清定时）。 */
    fun sleepExpired(q: AudiobookQueue, nowMs: Long): Boolean =
        q.sleepDeadlineMs > 0 && nowMs >= q.sleepDeadlineMs &&
            q.state == AudiobookState.PLAYING

    fun onSleepExpired(q: AudiobookQueue): AudiobookQueue =
        q.copy(state = AudiobookState.PAUSED, sleepDeadlineMs = 0L)

    /** 剩余睡眠分钟（向上取整，未设返回 0）。 */
    fun sleepRemainingMin(q: AudiobookQueue, nowMs: Long): Int {
        if (q.sleepDeadlineMs <= nowMs) return 0
        return ((q.sleepDeadlineMs - nowMs + 59_999) / 60_000).toInt()
    }

    /** 预取下一章判定：当前章读过 80% 就预取，避免章间卡顿。 */
    fun shouldPrefetchNext(charOffset: Int, chapterLength: Int): Boolean =
        chapterLength > 0 && charOffset >= chapterLength * 0.8

    /** 断点恢复：偏移超过章长时回到章首，避免 TTS 从尾部空转。 */
    fun restoreOffset(savedOffset: Int, chapterLength: Int): Int =
        if (chapterLength <= 0 || savedOffset >= chapterLength) 0
        else savedOffset.coerceAtLeast(0)
}
