package dev.yingzhou.app.data.identity

/**
 * 起播自愈 / 播放中自动换线路决策 + 候选源择优（必做档地基，纯逻辑；
 * 线路D已接取址自愈/择优，播放中卡顿自愈未接，见 IdentityWiring）。
 * 原则：失败自己恢复不只报错；换线防死循环（试过的线路不再试、总次数封顶）；
 * 择优不阻塞起播——探针没回来就先用当前最优已知线路起播，后台再优化。
 */

enum class PlaybackFailureKind {
    /** 取流/解析失败（源站挂、链接失效）：换源/换线路，重试同线路无意义。 */
    RESOLVE_FAILED,
    /** 网络超时/连接失败：同线路可短重试一次，再换。 */
    NETWORK_TIMEOUT,
    /** 解码/格式不支持：换线路（不同编码），重试无意义。 */
    DECODE_UNSUPPORTED,
    /** 播放中卡顿（缓冲超时）：先降清晰度同线路，无降档再换线路。 */
    STALL,
    /** 未知错误：保守重试一次。 */
    UNKNOWN,
}

enum class RecoveryAction { RETRY_SAME, SWITCH_LINE, DOWNGRADE_QUALITY, GIVE_UP }

data class RecoveryDecision(
    val action: RecoveryAction,
    /** SWITCH_LINE 时的目标线路 id；其余为 null。 */
    val targetLineId: String?,
    /** 执行前等待（退避），ms。 */
    val delayMs: Long,
    val reason: String,
)

/** 一条候选线路/候选源的已知指标；未知项用 null/0 表示，不编造。 */
data class LineCandidate(
    val lineId: String,
    val sourceId: String,
    /** 探针首包耗时 ms，null=未探。 */
    val probeMs: Long? = null,
    /** 清晰度高度（如 1080/720），0=未知。 */
    val heightPx: Int = 0,
    /** 历史成功率 0..1，null=无历史。 */
    val successRate: Double? = null,
    /** 最近一次失败时间戳 ms，0=无。 */
    val lastFailedAtMs: Long = 0L,
    val isCurrent: Boolean = false,
)

object PlaybackSelfHealRules {
    const val MAX_RECOVERY_ATTEMPTS = 4
    /** 播放中卡顿判定：连续缓冲超过此值才触发自愈，避免误判瞬时抖动。 */
    const val STALL_THRESHOLD_MS = 8_000L
    /** 同一线路失败后冷却期，冷却内不再选它。 */
    const val LINE_COOLDOWN_MS = 60_000L

    fun isStall(bufferingMs: Long): Boolean = bufferingMs >= STALL_THRESHOLD_MS

    /**
     * 自愈决策。[attempt] 本次播放已自愈次数（从 0 起）；[triedLineIds] 已试线路；
     * [canDowngrade] 当前线路有更低清晰度档；[candidates] 全部候选线路。
     */
    fun decide(
        failure: PlaybackFailureKind,
        attempt: Int,
        currentLineId: String?,
        triedLineIds: Set<String>,
        candidates: List<LineCandidate>,
        canDowngrade: Boolean = false,
        nowMs: Long = 0L,
    ): RecoveryDecision {
        if (attempt >= MAX_RECOVERY_ATTEMPTS) {
            return RecoveryDecision(RecoveryAction.GIVE_UP, null, 0L, "自愈次数已达上限")
        }
        val delay = backoffMs(attempt)
        when (failure) {
            PlaybackFailureKind.STALL -> {
                if (canDowngrade) {
                    return RecoveryDecision(RecoveryAction.DOWNGRADE_QUALITY, null, 0L, "卡顿先降清晰度")
                }
                return switchOrGiveUp(candidates, currentLineId, triedLineIds, delay, nowMs, "卡顿换线路")
            }
            PlaybackFailureKind.RESOLVE_FAILED, PlaybackFailureKind.DECODE_UNSUPPORTED ->
                return switchOrGiveUp(candidates, currentLineId, triedLineIds, delay, nowMs, "同线路重试无意义，直接换")
            PlaybackFailureKind.NETWORK_TIMEOUT, PlaybackFailureKind.UNKNOWN -> {
                // 同线路只重试一次（attempt==0 且当前线路未被标记试过失败时）。
                if (attempt == 0 && currentLineId != null && currentLineId !in triedLineIds) {
                    return RecoveryDecision(RecoveryAction.RETRY_SAME, null, delay, "网络抖动先重试同线路")
                }
                return switchOrGiveUp(candidates, currentLineId, triedLineIds, delay, nowMs, "重试仍失败，换线路")
            }
        }
    }

    private fun switchOrGiveUp(
        candidates: List<LineCandidate>,
        currentLineId: String?,
        triedLineIds: Set<String>,
        delayMs: Long,
        nowMs: Long,
        reason: String,
    ): RecoveryDecision {
        val next = SourceCandidateRanker.rank(candidates, nowMs)
            .firstOrNull { it.lineId != currentLineId && it.lineId !in triedLineIds }
        return if (next != null) {
            RecoveryDecision(RecoveryAction.SWITCH_LINE, next.lineId, delayMs, reason)
        } else {
            RecoveryDecision(RecoveryAction.GIVE_UP, null, 0L, "无未试过的候选线路")
        }
    }

    /** 指数退避：500ms 起翻倍，封顶 4s。 */
    fun backoffMs(attempt: Int): Long =
        (500L shl attempt.coerceIn(0, 3)).coerceAtMost(4_000L)
}

object SourceCandidateRanker {
    /**
     * 候选打分（越高越好）：速度（探针越快越高，未探给中性分不惩罚——
     * 不阻塞起播等探针）、清晰度、历史成功率；冷却期内失败线路大扣分。
     */
    fun score(c: LineCandidate, nowMs: Long = 0L): Double {
        var s = 0.0
        s += when {
            c.probeMs == null -> 25.0 // 未探中性：不因没探而排最后
            c.probeMs <= 300 -> 40.0
            c.probeMs <= 800 -> 32.0
            c.probeMs <= 2_000 -> 20.0
            c.probeMs <= 5_000 -> 8.0
            else -> 0.0
        }
        s += when {
            c.heightPx >= 2160 -> 30.0
            c.heightPx >= 1080 -> 26.0
            c.heightPx >= 720 -> 18.0
            c.heightPx >= 480 -> 10.0
            c.heightPx > 0 -> 4.0
            else -> 12.0 // 未知清晰度中性
        }
        s += (c.successRate ?: 0.7) * 30.0
        if (c.lastFailedAtMs > 0 && nowMs > 0 &&
            nowMs - c.lastFailedAtMs < PlaybackSelfHealRules.LINE_COOLDOWN_MS
        ) s -= 60.0
        return s
    }

    /** 排序：分高在前；同分保持输入序（稳定）。 */
    fun rank(candidates: List<LineCandidate>, nowMs: Long = 0L): List<LineCandidate> =
        candidates.withIndex()
            .sortedWith(compareByDescending<IndexedValue<LineCandidate>> { score(it.value, nowMs) }
                .thenBy { it.index })
            .map { it.value }

    /**
     * 不阻塞起播的选择：探针未齐也不等——直接返回当前排序第一；
     * [probeDeadlinePassed] 仅影响是否还值得后台继续探（由调用方决定），
     * 本函数永不返回“等待”状态。无候选返回 null。
     */
    fun pickForStartup(candidates: List<LineCandidate>, nowMs: Long = 0L): LineCandidate? =
        rank(candidates, nowMs).firstOrNull()

    /**
     * 起播后后台优化：已在播线路与更优候选分差超过阈值才建议无缝切换，
     * 小差距不折腾（避免频繁换线卡顿）。当前线路不在候选表返回 null。
     */
    fun betterLineAfterStartup(
        candidates: List<LineCandidate>,
        currentLineId: String,
        nowMs: Long = 0L,
        minGain: Double = 15.0,
    ): LineCandidate? {
        val current = candidates.firstOrNull { it.lineId == currentLineId } ?: return null
        val best = rank(candidates, nowMs).firstOrNull { it.lineId != currentLineId } ?: return null
        return if (score(best, nowMs) - score(current, nowMs) >= minGain) best else null
    }
}
