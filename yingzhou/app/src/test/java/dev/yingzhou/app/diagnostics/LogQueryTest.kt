package dev.yingzhou.app.diagnostics

import org.junit.Assert.*
import org.junit.Test

class LogQueryTest {
    private fun entry(id: Long, level: String, category: String, title: String,
        detail: String = "", method: String = "", address: String = "",
        status: Int = 0, elapsedMs: Long = 0, time: Long = id * 1000) =
        LogEntry(id, time, level, category, title, detail, method, address, status, elapsedMs)

    private val rows = listOf(
        entry(1, "INFO", "应用", "应用启动"),
        entry(2, "DEBUG", "网络", "HTTP 响应", method = "GET", status = 200, elapsedMs = 120),
        entry(3, "WARN", "接口", "下载重试", method = "GET", status = 403, elapsedMs = 1500),
        entry(4, "ERROR", "播放", "请求失败", detail = "SocketTimeoutException", method = "GET", elapsedMs = 5200),
        entry(5, "ERROR", "播放", "Exo 播放错误"),
        entry(6, "WARN", "接口", "HTTP 响应", method = "GET", status = 502, elapsedMs = 300),
    )

    @Test fun levelParseIsCaseInsensitiveAndDefaultsInfo() {
        assertEquals(LogLevel.ERROR, LogLevel.parse("error"))
        assertEquals(LogLevel.WARN, LogLevel.parse(" WARN "))
        assertEquals(LogLevel.INFO, LogLevel.parse("bogus"))
        assertTrue(LogLevel.ERROR.rank > LogLevel.WARN.rank)
    }

    @Test fun filterByMinLevelCategoryAndKeyword() {
        assertEquals(4, LogFilter(minLevel = LogLevel.WARN).apply(rows).size)
        assertEquals(2, LogFilter(categories = setOf("播放")).apply(rows).size)
        assertEquals(1, LogFilter(query = "403").apply(rows).size)
        assertEquals(2, LogFilter(query = "播放").apply(rows).size)
        assertEquals(0, LogFilter(minLevel = LogLevel.ERROR, categories = setOf("接口")).apply(rows).size)
    }

    @Test fun filterRequestsAndSlow() {
        assertEquals(4, LogFilter(onlyRequests = true).apply(rows).size)
        assertEquals(2, LogFilter(slowOnlyMs = 1000).apply(rows).size)
        assertTrue(LogFilter(minLevel = LogLevel.WARN, onlyRequests = true).describe().contains("仅网络请求"))
    }

    @Test fun statsCountsHttpBucketsAndElapsed() {
        val s = LogStats.of(rows)
        assertEquals(6, s.total)
        assertEquals(2, s.errors)
        assertEquals(2, s.warnings)
        assertEquals(4, s.requests)
        assertEquals(1, s.http2xx); assertEquals(1, s.http4xx); assertEquals(1, s.http5xx)
        assertEquals(1, s.failedRequests)
        assertEquals(5200, s.slowestMs)
        assertEquals(2, s.byCategory["播放"])
        assertEquals(2, s.byCategory["接口"])
    }

    @Test fun diagnoseSpeaksHumanAndStaysGrounded() {
        val hints = LogDiagnose.summarize(rows).joinToString("\n")
        assertTrue(hints.contains("错误集中在「播放」"))
        assertTrue(hints.contains("5xx"))
        assertTrue(hints.contains("4xx"))
        assertTrue(hints.contains("超时"))
        assertTrue(hints.contains("最慢请求 5200"))
        assertTrue(LogDiagnose.summarize(emptyList()).single().contains("暂无日志"))
        val calm = LogDiagnose.summarize(listOf(entry(1, "INFO", "应用", "应用启动")))
        assertTrue(calm.any { it.contains("无警告与错误") })
    }

    @Test fun readableExportHasHeaderDiagnosisAndRedacts() {
        val secret = entry(9, "ERROR", "接口", "下载失败 token=abc123secret",
            detail = "Authorization: Bearer abc123secret",
            method = "GET", address = "https://example.com/private/path.json?token=abc123secret",
            status = 500, elapsedMs = 42)
        val text = LogExport.readable(listOf(secret), "映舟 0.15.2", "级别≥错误", generatedAt = 1_700_000_000_000)
        assertTrue(text.contains("映舟诊断日志"))
        assertTrue(text.contains("诊断摘要"))
        assertTrue(text.contains("筛选：级别≥错误"))
        assertTrue(text.contains("HTTP 500"))
        assertFalse("导出不得含原始凭据", text.contains("abc123secret"))
        assertFalse("导出不得含原始路径", text.contains("/private/path"))
    }
}
