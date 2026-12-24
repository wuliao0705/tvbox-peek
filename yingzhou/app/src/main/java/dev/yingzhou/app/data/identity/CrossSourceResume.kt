package dev.yingzhou.app.data.identity

/**
 * 跨源续播与换源同集接续判定（必做档地基，纯逻辑；线路D已接 PlayerViewModel，见 IdentityWiring）。
 * 源挂了/换源时：定位目标源同集、把进度按比例带过去；本集看完则接下一集；
 * 目标源缺该集时明确给出降级（最近可用集）而不是假装同集。
 */

/** 原源的续播点。durationMs<=0 表示时长未知。 */
data class ResumePoint(
    val from: EpisodeKey,
    val positionMs: Long,
    val durationMs: Long,
)

enum class ResumeAction {
    /** 目标源有同集，从带过去的进度接着看。 */
    SAME_EPISODE,
    /** 本集已看完，接目标源下一集从头。 */
    NEXT_EPISODE,
    /** 目标源缺同集，降级到最近可用集（须向用户明示不是同集）。 */
    NEAREST_AVAILABLE,
    /** 目标源无任何可用集，无法接续。 */
    UNAVAILABLE,
}

data class CrossSourceResumeDecision(
    val action: ResumeAction,
    val target: EpisodeRef?,
    /** 建议起播位置（ms）；时长未知时原样带 positionMs（钳制非负）。 */
    val startPositionMs: Long,
    val reason: String,
)

object CrossSourceResumeRules {
    /** 看完判定：进度 ≥97%，或 ≥90% 且剩余 ≤90 秒。时长未知不判看完。 */
    fun isFinished(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0 || positionMs <= 0) return false
        val frac = positionMs.toDouble() / durationMs
        return frac >= 0.97 || (frac >= 0.90 && durationMs - positionMs <= 90_000L)
    }

    /**
     * 进度跨源换算：两边时长都已知且差异明显（不同剪辑版）时按比例换算，
     * 避免绝对位置落到片尾/片头错位；目标时长未知或接近时原样带。
     * 结果钳制在 [0, 目标时长-5s]（留尾巴不直接触发看完）。
     */
    fun carryPosition(positionMs: Long, fromDurationMs: Long, toDurationMs: Long): Long {
        val pos = positionMs.coerceAtLeast(0L)
        if (toDurationMs <= 0) return pos
        val carried = if (fromDurationMs > 0) {
            val ratio = toDurationMs.toDouble() / fromDurationMs
            if (ratio in 0.9..1.1) pos else (pos * ratio).toLong()
        } else pos
        val cap = (toDurationMs - 5_000L).coerceAtLeast(0L)
        return carried.coerceIn(0L, cap)
    }

    /**
     * 换源接续判定。[targetDurationsMs] 为目标集 id→时长（可空，缺失=未知）。
     */
    fun decide(
        point: ResumePoint,
        targetEpisodes: List<EpisodeRef>,
        targetDurationsMs: Map<String, Long> = emptyMap(),
    ): CrossSourceResumeDecision {
        val usable = targetEpisodes.filter { it.key.number != null }
        if (usable.isEmpty()) {
            return CrossSourceResumeDecision(ResumeAction.UNAVAILABLE, null, 0L, "目标源无可用集")
        }
        if (isFinished(point.positionMs, point.durationMs)) {
            val next = EpisodeMapping.findNextEpisode(point.from, usable)
            if (next != null) {
                return CrossSourceResumeDecision(ResumeAction.NEXT_EPISODE, next, 0L, "本集已看完，接下一集")
            }
            // 已是目标源最后一集：停在同集片尾，不乱跳。
            val same = EpisodeMapping.findSameEpisode(point.from, usable)
            if (same != null) {
                return CrossSourceResumeDecision(
                    ResumeAction.SAME_EPISODE, same,
                    carryPosition(point.positionMs, point.durationMs, targetDurationsMs[same.episodeId] ?: 0L),
                    "已看完且无下一集，停在同集",
                )
            }
        }
        val same = EpisodeMapping.findSameEpisode(point.from, usable)
        if (same != null) {
            return CrossSourceResumeDecision(
                ResumeAction.SAME_EPISODE, same,
                carryPosition(point.positionMs, point.durationMs, targetDurationsMs[same.episodeId] ?: 0L),
                "同集接续",
            )
        }
        // 缺同集：优先同季集号最接近且不小于原集号（宁可往后不回退重看），
        // 没有则同季最大集，再没有则全表最接近。
        val fromNum = point.from.number
        val nearest = if (fromNum != null) {
            val sameSeason = usable.filter { it.key.season == point.from.season && !it.key.special }
            sameSeason.filter { (it.key.number ?: 0) >= fromNum }.minByOrNull { it.key }
                ?: sameSeason.maxByOrNull { it.key }
                ?: usable.minByOrNull {
                    kotlin.math.abs(it.key.season - point.from.season) * 1000 +
                        kotlin.math.abs((it.key.number ?: 0) - fromNum)
                }
        } else {
            usable.minByOrNull { it.key }
        }
        return if (nearest != null) {
            CrossSourceResumeDecision(ResumeAction.NEAREST_AVAILABLE, nearest, 0L, "目标源缺同集，降级最近可用集")
        } else {
            CrossSourceResumeDecision(ResumeAction.UNAVAILABLE, null, 0L, "目标源无可用集")
        }
    }
}
