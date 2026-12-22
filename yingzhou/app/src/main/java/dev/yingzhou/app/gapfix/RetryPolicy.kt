package dev.yingzhou.app.gapfix

/**
 * 弱网重试策略（纯逻辑）。
 *
 * 背景：全 App 各 OkHttp client 超时不一（10–25s）、无统一重试分类，
 * 弱网下容易要么一次失败就白屏，要么多区块同时重试打爆源站。
 * 本策略只回答三件事：该不该重试、等多久、最多几次。
 * 抖动用确定性伪随机（由 seed 决定），便于单测与复现日志。
 */
object RetryPolicy {

    enum class Failure {
        TIMEOUT, DNS, CONNECTION_RESET, TLS,
        HTTP_429, HTTP_5XX, HTTP_4XX, HTTP_401_403,
        PARSE, CANCELLED, UNKNOWN
    }

    data class Decision(val retry: Boolean, val delayMs: Long, val reason: String)

    const val MAX_ATTEMPTS = 3
    const val BASE_DELAY_MS = 800L
    const val MAX_DELAY_MS = 20_000L

    /**
     * @param attempt 已失败次数（1 = 第一次失败后问要不要再试）。
     * @param retryAfterMs 服务端 Retry-After 换算的毫秒，<=0 表示没有。
     * @param seed 抖动种子，建议传请求 URL 的 hashCode，同一请求可复现。
     */
    fun decide(
        failure: Failure,
        attempt: Int,
        retryAfterMs: Long = 0,
        seed: Int = 0,
    ): Decision {
        if (attempt >= MAX_ATTEMPTS) return Decision(false, 0, "已达重试上限 $MAX_ATTEMPTS")
        when (failure) {
            Failure.CANCELLED -> return Decision(false, 0, "用户已取消，不重试")
            Failure.HTTP_4XX -> return Decision(false, 0, "请求本身有误（4xx），重试无用")
            Failure.HTTP_401_403 -> return Decision(false, 0, "登录态失效，应走重新登录而非重试")
            Failure.TLS -> return Decision(false, 0, "证书问题，重试无用且有安全风险")
            Failure.PARSE -> return Decision(false, 0, "内容解析失败，换源而非重试")
            else -> Unit
        }
        if ((failure == Failure.HTTP_429 || failure == Failure.HTTP_5XX) && retryAfterMs > 0) {
            return Decision(true, retryAfterMs.coerceAtMost(MAX_DELAY_MS), "按服务端 Retry-After 等待")
        }
        // 指数退避：800 / 1600 / 3200…，加 0–50% 确定性抖动防多区块同步重试。
        val exp = BASE_DELAY_MS shl (attempt - 1).coerceIn(0, 5)
        val jitter = ((seed.toLong() * 1103515245L + attempt * 12345L) and 0x7fffffffL) % (exp / 2 + 1)
        val delay = (exp + jitter).coerceAtMost(MAX_DELAY_MS)
        return Decision(true, delay, "弱网退避重试")
    }

    /** 由 HTTP 状态码分类；0 表示无响应（网络层失败由调用方按异常类型传）。 */
    fun fromHttpCode(code: Int): Failure = when {
        code == 401 || code == 403 -> Failure.HTTP_401_403
        code == 429 -> Failure.HTTP_429
        code in 500..599 -> Failure.HTTP_5XX
        code in 400..499 -> Failure.HTTP_4XX
        else -> Failure.UNKNOWN
    }

    /**
     * Retry-After 头解析（优化27-C）：秒数或 HTTP 日期两种形态，
     * 解析不出/已过期返回 0（走普通退避），上限钳 MAX_DELAY_MS。
     */
    fun parseRetryAfterMs(header: String?, nowMs: Long): Long {
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return 0
        value.toLongOrNull()?.let { seconds ->
            return if (seconds <= 0) 0 else (seconds * 1000).coerceAtMost(MAX_DELAY_MS)
        }
        val dateMs = runCatching {
            java.time.ZonedDateTime.parse(
                value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                .toInstant().toEpochMilli()
        }.getOrNull() ?: return 0
        return (dateMs - nowMs).coerceIn(0, MAX_DELAY_MS)
    }
}
