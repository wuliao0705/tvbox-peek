package dev.yingzhou.app.diagnostics

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 15 速度打点：关键链路每段毫秒进 AppLog「性能」类（日志页可筛选），
 * 验收拿改前/改后同段对比，不凭感觉称快了。begin 返回独立 token，
 * end/cancel 只结束自身计时，防并发请求串单/误取消（评审 P1-05）。
 */
object PerfTrace {
    private val starts = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val tokens = AtomicLong(0)

    fun begin(key: String): Long {
        val token = tokens.incrementAndGet()
        starts[key] = token to SystemClock.elapsedRealtime()
        return token
    }

    fun end(key: String, token: Long, title: String, detail: String = "") {
        val current = starts[key] ?: return
        if (current.first != token) return
        if (!starts.remove(key, current)) return
        AppLog.record("性能", title, detail = detail,
            elapsedMs = (SystemClock.elapsedRealtime() - current.second).coerceAtLeast(0))
    }

    fun record(title: String, elapsedMs: Long, detail: String = "") {
        AppLog.record("性能", title, detail = detail, elapsedMs = elapsedMs.coerceAtLeast(0))
    }

    fun cancel(key: String, token: Long) {
        val current = starts[key] ?: return
        if (current.first == token) starts.remove(key, current)
    }
}
