package dev.yingzhou.app.diagnostics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 日志分级 / 筛选 / 统计 / 诊断 / 可读导出的纯逻辑层（可单测，不依赖 Android）。
 * 存储与脱敏仍归 AppLog/LogRedaction；这里只对已脱敏条目做查询与呈现，
 * 导出时再过一遍 LogRedaction 兜底，任何路径都不输出原始地址与凭据。
 */

/** 四级严重度，rank 越大越严重；筛选与记录门槛都按 rank 比较。 */
enum class LogLevel(val rank: Int, val label: String) {
    DEBUG(0, "调试"), INFO(1, "信息"), WARN(2, "警告"), ERROR(3, "错误");

    companion object {
        fun parse(raw: String): LogLevel =
            entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: INFO
    }
}

fun LogEntry.levelEnum(): LogLevel = LogLevel.parse(level)

/** 筛选条件：最低级别 + 类别集合（空=全部）+ 关键词 + 仅请求/仅慢请求。 */
data class LogFilter(
    val query: String = "",
    val minLevel: LogLevel = LogLevel.DEBUG,
    val categories: Set<String> = emptySet(),
    val onlyRequests: Boolean = false,
    val slowOnlyMs: Long = 0,
) {
    fun matches(e: LogEntry): Boolean {
        if (e.levelEnum().rank < minLevel.rank) return false
        if (categories.isNotEmpty() && e.category !in categories) return false
        if (onlyRequests && e.method.isBlank()) return false
        if (slowOnlyMs > 0 && e.elapsedMs < slowOnlyMs) return false
        val q = query.trim()
        if (q.isEmpty()) return true
        // 关键词可命中标题/详情/类别/级别/HTTP 状态码（如搜 403、超时、播放）。
        return listOf(e.title, e.detail, e.category, e.level, e.address,
            if (e.status != 0) e.status.toString() else "")
            .any { it.contains(q, ignoreCase = true) }
    }

    fun apply(rows: List<LogEntry>): List<LogEntry> = rows.filter(::matches)

    /** 人读筛选说明，写进导出报告头，拿到文件的人知道这批日志怎么筛的。 */
    fun describe(): String = buildList {
        add("级别≥${minLevel.label}")
        if (categories.isNotEmpty()) add("类别=${categories.joinToString("/")}")
        if (onlyRequests) add("仅网络请求")
        if (slowOnlyMs > 0) add("耗时≥${slowOnlyMs}ms")
        if (query.isNotBlank()) add("关键词「${query.trim()}」")
    }.joinToString(" · ")
}

/** 一批日志的统计快照：级别/类别分布、请求健康度、耗时。 */
data class LogStats(
    val total: Int,
    val byLevel: Map<LogLevel, Int>,
    val byCategory: Map<String, Int>,
    val requests: Int,
    val http2xx: Int, val http3xx: Int, val http4xx: Int, val http5xx: Int,
    val failedRequests: Int,
    val slowestMs: Long,
    val averageMs: Long,
    val firstTime: Long,
    val lastTime: Long,
) {
    val errors: Int get() = byLevel[LogLevel.ERROR] ?: 0
    val warnings: Int get() = byLevel[LogLevel.WARN] ?: 0

    companion object {
        fun of(rows: List<LogEntry>): LogStats {
            val timed = rows.filter { it.elapsedMs > 0 }
            return LogStats(
                total = rows.size,
                byLevel = rows.groupingBy { it.levelEnum() }.eachCount(),
                byCategory = rows.groupingBy { it.category }.eachCount()
                    .entries.sortedByDescending { it.value }.associate { it.key to it.value },
                requests = rows.count { it.method.isNotBlank() },
                http2xx = rows.count { it.status in 200..299 },
                http3xx = rows.count { it.status in 300..399 },
                http4xx = rows.count { it.status in 400..499 },
                http5xx = rows.count { it.status in 500..599 },
                failedRequests = rows.count { it.method.isNotBlank() && it.status == 0 && it.levelEnum() == LogLevel.ERROR },
                slowestMs = timed.maxOfOrNull { it.elapsedMs } ?: 0,
                averageMs = if (timed.isEmpty()) 0 else timed.sumOf { it.elapsedMs } / timed.size,
                firstTime = rows.minOfOrNull { it.time } ?: 0,
                lastTime = rows.maxOfOrNull { it.time } ?: 0,
            )
        }
    }
}

/**
 * 诊断摘要：把原始条目翻成可读结论（哪类错误最多、是否服务端问题、是否超时/慢）。
 * 只陈述数据支持的判断，不编造根因；无异常时明确说无异常。
 */
object LogDiagnose {
    fun summarize(rows: List<LogEntry>): List<String> {
        if (rows.isEmpty()) return listOf("暂无日志，先操作 App 再回来查看。")
        val stats = LogStats.of(rows)
        val hints = mutableListOf<String>()
        rows.lastOrNull { it.category == "上次退出" }?.let { exit ->
            hints += when (exit.levelEnum()) {
                LogLevel.ERROR -> "上次退出异常：${exit.title}（点「上次退出」看详情）"
                LogLevel.WARN -> "上次退出需留意：${exit.title}（点「上次退出」看详情）"
                else -> "上次退出正常：${exit.title}"
            }
        }
        if (stats.errors == 0 && stats.warnings == 0) {
            hints += "本批 ${stats.total} 条无警告与错误，运行平稳。"
        } else {
            val topError = rows.filter { it.levelEnum() == LogLevel.ERROR }
                .groupingBy { it.category }.eachCount().maxByOrNull { it.value }
            if (topError != null) hints += "错误集中在「${topError.key}」：${topError.value} 条（共 ${stats.errors} 条错误、${stats.warnings} 条警告）。"
            val repeated = rows.filter { it.levelEnum().rank >= LogLevel.WARN.rank }
                .groupingBy { it.title }.eachCount().filter { it.value >= 3 }
                .maxByOrNull { it.value }
            if (repeated != null) hints += "「${repeated.key}」重复出现 ${repeated.value} 次，优先查这一条。"
        }
        if (stats.http5xx > 0) hints += "服务端错误（5xx）${stats.http5xx} 次，多为站源/接口侧问题，换站源或稍后重试。"
        if (stats.http4xx > 0) hints += "请求被拒（4xx）${stats.http4xx} 次，常见于接口失效、需要登录或防盗链。"
        if (stats.failedRequests > 0) hints += "网络请求直接失败 ${stats.failedRequests} 次（无响应），检查网络/代理/DNS。"
        val timeouts = rows.count {
            it.detail.contains("Timeout", true) || it.title.contains("超时")
        }
        if (timeouts > 0) hints += "超时相关 $timeouts 条，网络延迟或站源响应慢。"
        if (stats.slowestMs >= 3000) hints += "最慢请求 ${stats.slowestMs} ms（平均 ${stats.averageMs} ms），慢请求可用「仅慢请求」筛选定位。"
        return hints
    }
}

/** 可读文本报告导出：报告头（版本/时间/筛选/统计/诊断）+ 逐条人读日志。 */
object LogExport {
    private fun clock(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date(time))

    fun readable(rows: List<LogEntry>, appVersion: String, filterDesc: String,
        generatedAt: Long = System.currentTimeMillis()): String {
        val stats = LogStats.of(rows)
        val sb = StringBuilder()
        sb.appendLine("映舟诊断日志")
        sb.appendLine("版本：$appVersion · 导出：${clock(generatedAt)}")
        sb.appendLine("筛选：$filterDesc")
        sb.appendLine("条数：${stats.total}（错误 ${stats.errors} · 警告 ${stats.warnings} · 请求 ${stats.requests}）")
        if (stats.total > 0) sb.appendLine("时间范围：${clock(stats.firstTime)} ~ ${clock(stats.lastTime)}")
        if (stats.requests > 0) sb.appendLine(
            "HTTP：2xx ${stats.http2xx} · 3xx ${stats.http3xx} · 4xx ${stats.http4xx} · 5xx ${stats.http5xx}" +
                " · 无响应失败 ${stats.failedRequests} · 最慢 ${stats.slowestMs}ms · 平均 ${stats.averageMs}ms")
        sb.appendLine()
        sb.appendLine("== 诊断摘要 ==")
        LogDiagnose.summarize(rows).forEach { sb.appendLine("- $it") }
        sb.appendLine()
        sb.appendLine("== 日志明细（旧→新）==")
        rows.sortedBy { it.time }.forEach { e ->
            val level = e.levelEnum()
            sb.append('[').append(clock(e.time)).append("] ")
                .append(level.name).append(' ').append(e.category).append(" · ")
                .append(LogRedaction.text(e.title, 300))
            val meta = listOfNotNull(
                e.method.takeIf { it.isNotBlank() },
                e.address.takeIf { it.isNotBlank() }?.let { LogRedaction.address(it) },
                e.status.takeIf { it != 0 }?.let { "HTTP $it" },
                e.elapsedMs.takeIf { it > 0 }?.let { "${it}ms" },
            )
            if (meta.isNotEmpty()) sb.appendLine().append("    ").append(meta.joinToString(" · "))
            if (e.detail.isNotBlank()) {
                LogRedaction.text(e.detail, if (e.category == "上次退出") 12_000 else 2400)
                    .lineSequence().forEach { line -> sb.appendLine().append("    ").append(line) }
            }
            sb.appendLine()
        }
        return sb.toString()
    }
}
