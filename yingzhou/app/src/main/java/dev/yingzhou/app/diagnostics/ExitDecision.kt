package dev.yingzhou.app.diagnostics

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Numeric reason codes are Android's published ApplicationExitInfo constants. No raw OS trace is exported. */
internal data class SystemExit(val at: Long, val pid: Int, val reason: Int, val status: Int,
    val pss: Long = 0, val rss: Long = 0, val importance: Int = 0, val trace: String = "")
internal data class ExitReport(val title: String, val level: String, val detail: String)

internal fun matchExit(mark: SessionMark, until: Long, history: List<SystemExit>): SystemExit? =
    history.filter { (mark.pid == 0 || it.pid == mark.pid) && it.at in mark.started..until }.maxByOrNull { it.at }

// REASON_SIGNALED(2) 的 status 是信号号：致命信号与 CRASH_NATIVE 同级，
// 不能因为系统没归到 reason=5 就误判成「正常终止」。
internal val FATAL_SIGNALS = mapOf(
    4 to "SIGILL", 6 to "SIGABRT", 7 to "SIGBUS", 8 to "SIGFPE", 11 to "SIGSEGV",
)

internal fun reviewExit(mark: SessionMark, exit: SystemExit?, unavailable: String): ExitReport {
    val fatal = mark.crash.isNotBlank()
    val fatalSignal = if (exit?.reason == 2) FATAL_SIGNALS[exit.status] else null
    val cause = when {
        fatal && mark.crash.lineSequence().any {
            it == "java.lang.OutOfMemoryError" || it == "根因 · java.lang.OutOfMemoryError" || it == "附带异常 · java.lang.OutOfMemoryError"
        } -> "应用内存溢出"
        fatal -> "应用未捕获异常"
        else -> when (exit?.reason) {
            1 -> "进程主动退出"
            2 -> if (fatalSignal != null) "原生崩溃（$fatalSignal）" else "进程收到终止信号"
            3 -> "系统低内存回收"
            4 -> "应用崩溃"
            5 -> "原生崩溃"
            6 -> "应用无响应（ANR）"
            7 -> "进程初始化失败"
            8 -> "权限发生变化"
            9 -> "系统判定资源使用过高"
            10 -> "用户请求结束应用"
            11 -> "用户已停止"
            12 -> "依赖进程退出"
            14 -> "系统冻结进程时终止"
            15 -> "应用状态变更"
            16 -> "应用更新"
            else -> "退出原因未知"
        }
    }
    val level = when {
        fatal || fatalSignal != null || exit?.reason in setOf(4, 5, 6, 7) -> "ERROR"
        exit?.reason in setOf(1, 8, 10, 11, 15, 16) -> "INFO"
        else -> "WARN"
    }
    val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.ROOT)
    val detail = buildString {
        append("版本 ${mark.version} · ${fmt.format(Date(mark.started))} 启动 · ${mark.state}")
        if (mark.stage.isNotBlank()) append("\n最后播放阶段 · ${mark.stage}")
        if (mark.requestId > 0) append(" · 请求 #${mark.requestId}")
        append("\n最后记录 ${fmt.format(Date(mark.updated))}")
        if (exit == null) append("\n$unavailable") else {
            append("\n系统退出 ${fmt.format(Date(exit.at))} · PID ${exit.pid} · 原因码 ${exit.reason} · 状态 ${exit.status}")
            if (exit.pss > 0) append(" · PSS ${exit.pss / 1024} MiB")
            if (exit.rss > 0) append(" · RSS ${exit.rss / 1024} MiB")
            if (exit.importance > 0) append(" · 重要性 ${exit.importance}")
            if (exit.trace.isNotBlank()) append("\n${exit.trace}")
        }
        if (fatal) append("\n${mark.crash}")
    }
    return ExitReport("上次退出 · $cause", level, detail)
}

