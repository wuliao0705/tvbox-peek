package dev.yingzhou.app.music

/** Music plugin health/cooldown routing (LX/MusicFree ecosystem idea). Pure logic. */
object PluginRoutePolicy {
    data class Health(val id: String, val failures: Int = 0, val lastFailMs: Long = 0L,
                      val successes: Int = 0, val avgLatencyMs: Long = 0L)
    fun cooldownMs(failures: Int): Long = when {
        failures <= 0 -> 0L; failures == 1 -> 30_000L; failures == 2 -> 120_000L; else -> 600_000L
    }
    fun isCooling(h: Health, nowMs: Long): Boolean =
        h.failures > 0 && nowMs - h.lastFailMs < cooldownMs(h.failures)
    /** Order plugin ids: healthy first, then fewer failures, more successes, lower latency. */
    fun order(ids: List<String>, health: Map<String, Health>, nowMs: Long): List<String> =
        ids.sortedWith(
            compareBy<String> { isCooling(health[it] ?: Health(it), nowMs) }
                .thenBy { (health[it]?.failures ?: 0) }
                .thenByDescending { health[it]?.successes ?: 0 }
                .thenBy { val l = health[it]?.avgLatencyMs ?: 0L; if (l == 0L) Long.MAX_VALUE else l }
        )
    fun onFailure(h: Health, nowMs: Long): Health = h.copy(failures = h.failures + 1, lastFailMs = nowMs)
    fun onSuccess(h: Health, latencyMs: Long): Health {
        val n = h.successes + 1
        val avg = if (h.avgLatencyMs == 0L) latencyMs else (h.avgLatencyMs * h.successes + latencyMs) / n
        return h.copy(failures = 0, successes = n, avgLatencyMs = avg)
    }
}
