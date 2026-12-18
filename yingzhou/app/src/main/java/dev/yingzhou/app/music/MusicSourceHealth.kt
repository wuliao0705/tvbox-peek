package dev.yingzhou.app.music

// 作者：无聊
// 音源健康（10 条）：取链成功/失败实测统计替代写死状态文字。
// 纯规则可单测；持久化在 MusicLibraryStore。

data class MusicSourceHealth(
    val success: Int = 0,
    val failure: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastAtMs: Long = 0L,
    val lastError: String = "",
) {
    val total: Int get() = success + failure
    val successRate: Float get() =
        if (total == 0) -1f else success.toFloat() / total
}

object MusicSourceHealthRules {
    /** 连败达到此数且在冷却期内，兜底时排到最后/有替代时跳过。 */
    const val COOLDOWN_FAILURES = 3
    const val COOLDOWN_MS = 30L * 60L * 1000L

    fun label(health: MusicSourceHealth?): String = when {
        health == null || health.total == 0 -> "未检测"
        health.consecutiveFailures >= COOLDOWN_FAILURES -> "不可用"
        health.successRate >= 0.8f -> "可用"
        health.success > 0 -> "部分可用"
        else -> "不可用"
    }

    fun detail(health: MusicSourceHealth?): String {
        if (health == null || health.total == 0) return "点「检测」或播放一首后显示实测状态"
        val rate = (health.successRate * 100).toInt()
        val base = "取链成功 ${health.success}/${health.total}（$rate%）"
        return if (health.consecutiveFailures > 0 && health.lastError.isNotBlank())
            "$base · 最近失败：${health.lastError.take(40)}" else base
    }

    fun isCooledDown(health: MusicSourceHealth?, nowMs: Long): Boolean =
        health != null &&
            health.consecutiveFailures >= COOLDOWN_FAILURES &&
            nowMs - health.lastAtMs < COOLDOWN_MS

    /** 排序分：成功率优先，未检测居中，冷却垫底。 */
    fun score(health: MusicSourceHealth?, nowMs: Long): Float = when {
        isCooledDown(health, nowMs) -> -2f
        health == null || health.total == 0 -> 0.5f
        else -> health.successRate
    }

    fun record(
        old: MusicSourceHealth?, ok: Boolean, error: String, nowMs: Long,
    ): MusicSourceHealth {
        val base = old ?: MusicSourceHealth()
        return if (ok) base.copy(
            success = base.success + 1, consecutiveFailures = 0,
            lastAtMs = nowMs, lastError = "",
        ) else base.copy(
            failure = base.failure + 1,
            consecutiveFailures = base.consecutiveFailures + 1,
            lastAtMs = nowMs, lastError = error,
        )
    }
}
