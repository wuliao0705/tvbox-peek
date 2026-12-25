package dev.yingzhou.app.player

/**
 * 已下载播客/有声条目保留计划纯逻辑。
 * 思路参考 y20k/escapepod（MIT，Android 播客播放器），只借鉴概念，不复制代码。
 * 只输出建议清理清单，不执行删除；删除仍由用户确认流程承担。
 */
object EpisodeRetentionPlanner {
    enum class PlayState { FINISHED, IN_PROGRESS, UNPLAYED, UNKNOWN }
    data class Episode(val id: String, val downloadedAtMs: Long, val sizeBytes: Long,
                       val pinned: Boolean = false, val playState: PlayState = PlayState.UNKNOWN,
                       val resumePositionMs: Long = 0L, val downloadComplete: Boolean = true)
    data class Policy(val keepNewestCount: Int, val maxAgeMs: Long = 0L)
    data class Plan(val cleanupCandidateIds: List<String>, val protectedReasons: Map<String, String>,
                    val diagnostics: List<String>)

    /**
     * 规则：固定/未听完/有续播位置/状态未知/下载未完成/时间戳异常一律保护；
     * 其余已听完条目保留最新 keepNewestCount 个，超出或超龄者进候选；
     * 策略无效返回空计划不猜阈值；同时间以稳定 ID 打破平局。
     */
    fun plan(episodes: List<Episode>, policy: Policy, nowMs: Long): Plan {
        if (policy.keepNewestCount < 0 || policy.maxAgeMs < 0 || nowMs < 0)
            return Plan(emptyList(), emptyMap(), listOf("invalid_policy"))
        val protectedReasons = linkedMapOf<String, String>()
        val eligible = mutableListOf<Episode>()
        for (e in episodes) {
            val reason = when {
                e.id.isBlank() -> "blank_id"
                e.pinned -> "pinned"
                !e.downloadComplete -> "download_incomplete"
                e.playState != PlayState.FINISHED -> "not_finished:${e.playState}"
                e.resumePositionMs > 0 -> "has_resume_position"
                e.downloadedAtMs < 0 || e.downloadedAtMs > nowMs -> "bad_timestamp"
                e.sizeBytes < 0 -> "bad_size"
                else -> null
            }
            if (reason != null) protectedReasons[e.id] = reason else eligible += e
        }
        val sorted = eligible.sortedWith(
            compareByDescending<Episode> { it.downloadedAtMs }.thenBy { it.id })
        val candidates = sorted.filterIndexed { index, e ->
            index >= policy.keepNewestCount ||
                (policy.maxAgeMs > 0 && nowMs - e.downloadedAtMs > policy.maxAgeMs)
        }
        // 候选按最旧优先展示，方便用户先审最旧的
        val ordered = candidates.sortedWith(
            compareBy<Episode> { it.downloadedAtMs }.thenBy { it.id })
        return Plan(ordered.map { it.id }, protectedReasons, emptyList())
    }
}
