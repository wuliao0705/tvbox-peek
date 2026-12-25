package dev.yingzhou.app.subscription

/**
 * 直播录制预约冲突规划纯逻辑。
 * 思路参考 Axon07/Channelbox（GPL-3.0，Android TV 直播/录制），只借鉴概念，不复制代码。
 * 只产出预约与冲突结果，不抓流、不执行录制、不处理加密流。
 */
object RecordingReservationPlanner {
    enum class Rights { ALLOWED, FORBIDDEN, UNKNOWN }
    data class Reservation(val id: String, val channelId: String, val startMs: Long,
                           val endMs: Long, val rights: Rights,
                           val epgVersion: Long = 0L)
    data class Plan(val acceptedIds: List<String>, val rejected: Map<String, String>,
                    val needsConfirmationIds: List<String>, val diagnostics: List<String>)

    /**
     * 规则：仅明确允许录制的来源可预约，禁止/不明直接拒绝；
     * 区间须正时长，边界相接不算冲突；并发容量未知时待确认不假定可并行；
     * EPG 版本与当前不一致要求重校验；冲突按开始时间先到先得、稳定 ID 打破平局。
     */
    fun plan(reservations: List<Reservation>, maxConcurrent: Int?,
             currentEpgVersion: Long? = null): Plan {
        val rejected = linkedMapOf<String, String>()
        val needsConfirmation = mutableListOf<String>()
        val diagnostics = mutableListOf<String>()
        if (maxConcurrent != null && maxConcurrent <= 0)
            return Plan(emptyList(), reservations.associate { it.id to "invalid_capacity" },
                emptyList(), listOf("invalid_capacity"))
        val usable = mutableListOf<Reservation>()
        for (r in reservations) {
            when {
                r.id.isBlank() || r.channelId.isBlank() -> rejected[r.id] = "blank_identity"
                r.rights != Rights.ALLOWED -> rejected[r.id] = "rights_not_allowed:${r.rights}"
                r.endMs <= r.startMs -> rejected[r.id] = "non_positive_duration"
                currentEpgVersion != null && r.epgVersion != currentEpgVersion ->
                    needsConfirmation += r.id
                else -> usable += r
            }
        }
        if (maxConcurrent == null) {
            // 容量未知：全部待确认，不假定可并行录制
            return Plan(emptyList(), rejected,
                (needsConfirmation + usable.map { it.id }).distinct(),
                diagnostics + "capacity_unknown")
        }
        val sorted = usable.sortedWith(
            compareBy<Reservation> { it.startMs }.thenBy { it.id })
        val accepted = mutableListOf<Reservation>()
        for (r in sorted) {
            val overlapping = accepted.count { it.startMs < r.endMs && r.startMs < it.endMs }
            if (overlapping >= maxConcurrent) rejected[r.id] = "capacity_conflict"
            else accepted += r
        }
        return Plan(accepted.map { it.id }, rejected, needsConfirmation.distinct(), diagnostics)
    }
}
