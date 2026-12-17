package dev.yingzhou.app.player

/** Live multi-line failover (distilled from IPTV players: mytv/OwnTV ideas). Pure logic. */
object LiveFailoverPolicy {
    data class Line(val id: String, val failures: Int = 0, val lastFailMs: Long = 0L, val lastOkMs: Long = 0L)
    enum class ErrorKind { NETWORK, TIMEOUT, HTTP_5XX, HTTP_4XX, AUTH, DECODE, UNKNOWN }
    fun cooldownMs(failures: Int): Long = when {
        failures <= 0 -> 0L; failures == 1 -> 5_000L; failures == 2 -> 15_000L
        failures == 3 -> 45_000L; else -> 120_000L
    }
    fun shouldFailover(kind: ErrorKind): Boolean = kind != ErrorKind.AUTH
    /** Next line to try, or null to stay/stop. Auth errors never rotate (would burn every line). */
    fun next(currentId: String, lines: List<Line>, nowMs: Long, kind: ErrorKind): Line? {
        if (!shouldFailover(kind) || lines.size < 2) return null
        return lines.filter { it.id != currentId }
            // 时钟回拨时 now<lastFail 不应永久冷却：负差按已冷却处理。
            .filter { it.lastFailMs <= 0 || nowMs < it.lastFailMs ||
                nowMs - it.lastFailMs >= cooldownMs(it.failures) }
            .sortedWith(compareBy<Line> { it.failures }.thenByDescending { it.lastOkMs })
            .firstOrNull()
    }
    fun onFailure(line: Line, nowMs: Long): Line =
        line.copy(failures = (line.failures + 1).coerceAtMost(10), lastFailMs = nowMs)
    fun onSuccess(line: Line, nowMs: Long): Line = line.copy(failures = 0, lastOkMs = nowMs)
}
