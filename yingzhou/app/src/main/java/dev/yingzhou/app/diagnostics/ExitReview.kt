package dev.yingzhou.app.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi

internal fun previousExit(context: Context, old: SessionMark, started: Long): ExitReport {
    if (Build.VERSION.SDK_INT < 30) return reviewExit(old, null, "系统版本低于 Android 11，仅保留应用内诊断")
    return runCatching { Api30.review(context, old, started) }
        .getOrElse { reviewExit(old, null, "系统退出记录读取失败 · ${it.javaClass.simpleName}") }
}

@RequiresApi(30)
private object Api30 {
    fun review(context: Context, old: SessionMark, started: Long): ExitReport {
        val manager = context.getSystemService(ActivityManager::class.java)
        val history = manager.getHistoricalProcessExitReasons(context.packageName, old.pid, 10)
            .filter { it.processName == context.packageName }
        val selected = matchExit(old, started, history.map {
            SystemExit(it.timestamp, it.pid, it.reason, it.status, it.pss, it.rss, it.importance)
        })
        val trace = if (selected != null && selected.reason in setOf(5, 6)) runCatching {
            val info = history.first { it.timestamp == selected.at && it.pid == selected.pid }
            info.traceInputStream?.use(::systemTraceSummary) ?: "系统未提供可读跟踪文件"
        }.getOrDefault("系统跟踪文件读取受限") else ""
        return reviewExit(old, selected?.copy(trace = trace), "系统未返回匹配的退出信息，保留最后阶段供排查")
    }
}
