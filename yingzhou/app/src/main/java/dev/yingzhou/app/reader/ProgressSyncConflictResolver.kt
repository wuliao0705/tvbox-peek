package dev.yingzhou.app.reader

/**
 * 阅读/听书进度多端同步冲突合并纯逻辑。
 * 思路参考 KOReader / Quinio / LightRead 的公开同步概念，只借鉴口径，不复制代码。
 * 锚点定位仍归 ReadingLocator，这里只决定两端进度谁胜出、是否需要提示用户。
 */
object ProgressSyncConflictResolver {

    enum class Decision { KEEP_LOCAL, TAKE_REMOTE, ASK_USER, ALREADY_SAME }

    data class Progress(
        val itemKey: String,
        /** 0..1 全书比例，NaN 视为未知。 */
        val fraction: Double,
        val chapterIndex: Int = 0,
        val updatedAtMillis: Long = 0L,
        val deviceId: String = "",
        val finished: Boolean = false,
    )

    data class Result(
        val decision: Decision,
        val winner: Progress,
        val reason: String,
    )

    /** 两端比例差小于此值视为同一位置，不打扰用户。 */
    const val SAME_EPSILON = 0.005
    /** 时钟偏差容忍：时间差在此内不靠时间戳判胜负。 */
    const val CLOCK_SKEW_MILLIS = 5 * 60_000L
    /** 比例差超过此值且时间接近，视为真冲突请用户选。 */
    const val CONFLICT_GAP = 0.10

    private fun sane(p: Progress): Progress = p.copy(
        fraction = when {
            p.fraction.isNaN() -> 0.0
            else -> p.fraction.coerceIn(0.0, 1.0)
        },
        chapterIndex = p.chapterIndex.coerceAtLeast(0),
        updatedAtMillis = p.updatedAtMillis.coerceAtLeast(0L),
        finished = p.finished || p.fraction >= 0.995,
    )

    fun resolve(localRaw: Progress, remoteRaw: Progress): Result {
        val local = sane(localRaw)
        val remote = sane(remoteRaw)
        if (local.itemKey != remote.itemKey) {
            return Result(Decision.KEEP_LOCAL, local, "条目不一致，不合并")
        }
        val gap = kotlin.math.abs(local.fraction - remote.fraction)
        if (gap <= SAME_EPSILON && local.chapterIndex == remote.chapterIndex) {
            val winner = if (remote.updatedAtMillis > local.updatedAtMillis) remote else local
            return Result(Decision.ALREADY_SAME, winner, "位置基本一致")
        }
        // 已读完不被未读完的旧进度覆盖，除非对方明确重读（时间明显更新且比例很低）。
        if (local.finished != remote.finished) {
            val finishedSide = if (local.finished) local else remote
            val other = if (local.finished) remote else local
            val reread = other.updatedAtMillis > finishedSide.updatedAtMillis + CLOCK_SKEW_MILLIS &&
                other.fraction < 0.20
            if (!reread) {
                return Result(
                    if (local.finished) Decision.KEEP_LOCAL else Decision.TAKE_REMOTE,
                    finishedSide, "已读完优先，防旧进度回滚",
                )
            }
            return Result(
                if (local.finished) Decision.TAKE_REMOTE else Decision.KEEP_LOCAL,
                other, "对方已重读，跟随重读进度",
            )
        }
        val timeDiff = remote.updatedAtMillis - local.updatedAtMillis
        if (kotlin.math.abs(timeDiff) > CLOCK_SKEW_MILLIS) {
            return if (timeDiff > 0) {
                Result(Decision.TAKE_REMOTE, remote, "远端更新时间明显更晚")
            } else {
                Result(Decision.KEEP_LOCAL, local, "本地更新时间明显更晚")
            }
        }
        // 时间接近：小差距跟更靠前者（防回退），大差距交用户选，避免串进度。
        if (gap > CONFLICT_GAP) {
            return Result(Decision.ASK_USER, local, "两端位置差过大且时间接近")
        }
        val winner = if (remote.fraction > local.fraction) remote else local
        return Result(
            if (winner === remote) Decision.TAKE_REMOTE else Decision.KEEP_LOCAL,
            winner, "时间接近，跟更靠前位置防回退",
        )
    }
}
