package dev.yingzhou.app.diagnostics

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class SessionJournalTest {
    private fun <T> journal(run: (java.io.File) -> T): T {
        val dir = Files.createTempDirectory("yz-diag-").toFile()
        return try { run(dir) } finally { dir.deleteRecursively() }
    }
    @Test fun fatalSurvivesNewProcessAndRetainsLastStage() = journal { dir ->
        val first = SessionJournal(dir)
        assertNull(first.begin(SessionMark(1000, 10, "0.8.0")))
        first.update("进入前台", "准备播放器", 17)
        val error = IllegalStateException("token=NEVER_LOG url=https://test.invalid/private?token=NEVER_LOG")
        error.stackTrace = Array(20) { StackTraceElement("a.C$it", "play", "Source.kt", it + 1) }
        first.fatal(Thread.currentThread(), error)
        first.update(stage = "晚到的普通事件", requestId = 18)
        val previous = SessionJournal(dir).begin(SessionMark(2000, 11, "0.8.0"))!!
        assertEquals("准备播放器", previous.stage)
        assertEquals(17L, previous.requestId)
        assertTrue(previous.crash.contains("IllegalStateException"))
        assertTrue(previous.crash.contains("C11.play:12"))
        assertFalse(previous.crash.contains("NEVER_LOG"))
        assertFalse(previous.crash.contains("Source.kt"))
    }
    @Test fun corruptJournalDoesNotBlockFreshStart() = journal { dir ->
        java.io.File(dir, "session.json").writeText("broken")
        assertNull(SessionJournal(dir).begin(SessionMark(1000, 10, "v")))
        assertEquals(10, SessionJournal(dir).begin(SessionMark(2000, 11, "v"))!!.pid)
    }
    @Test fun clearRemovesEvidenceAndLateWrites() = journal { dir ->
        val j = SessionJournal(dir)
        j.begin(SessionMark(1000, 10, "v"))
        j.stop(); j.update(stage = "old"); j.fatal(Thread.currentThread(), Error("old"))
        assertFalse(java.io.File(dir, "session.json").exists())
        assertNull(j.begin(SessionMark(2000, 11, "v")))
    }
    @Test fun forwardingRunsAfterRecordingAndWriteFailureStillForwards() {
        val steps = mutableListOf<String>()
        val original = Thread.UncaughtExceptionHandler { _, _ -> steps += "original" }
        val handler = RecordingHandler(original, { _, _ -> steps += "write" }, { steps += "terminate" })
        handler.uncaughtException(Thread.currentThread(), Error())
        assertEquals(listOf("write", "original"), steps)
        val failing = RecordingHandler(original, { _, _ -> throw java.io.IOException() }, { steps += "terminate" })
        failing.uncaughtException(Thread.currentThread(), Error())
        assertEquals("original", steps.last())
    }
    @Test fun missingOrThrowingOriginalTerminates() {
        var terminated = 0
        RecordingHandler(null, { _, _ -> }, { terminated++ }).uncaughtException(Thread.currentThread(), Error())
        RecordingHandler(Thread.UncaughtExceptionHandler { _, _ -> error("failure") }, { _, _ -> }, { terminated++ })
            .uncaughtException(Thread.currentThread(), Error())
        assertEquals(2, terminated)
    }
    @Test fun recursiveHandlerHasSingleRecord() {
        var count = 0
        lateinit var h: RecordingHandler
        h = RecordingHandler(Thread.UncaughtExceptionHandler { t, e -> h.uncaughtException(t, e) }, { _, _ -> count++ }, {})
        h.uncaughtException(Thread.currentThread(), Error())
        assertEquals(1, count)
    }
    @Test fun exitSelectionRequiresPidAndTimeWindow() {
        val mark = SessionMark(1000, 7, "v")
        val chosen = SystemExit(1500, 7, 5, 11)
        assertEquals(chosen, matchExit(mark, 2000, listOf(SystemExit(999, 7, 4, 0),
            SystemExit(1600, 8, 4, 0), SystemExit(2001, 7, 4, 0), chosen)))
        assertNull(matchExit(mark, 1200, listOf(chosen)))
    }
    @Test fun reportsSeparateCrashLowMemoryUserExitAndUnknown() {
        val mark = SessionMark(1000, 7, "v", stage = "自动换集", requestId = 2)
        val cases = mapOf(3 to ("低内存" to "WARN"), 4 to ("应用崩溃" to "ERROR"),
            5 to ("原生崩溃" to "ERROR"), 6 to ("ANR" to "ERROR"),
            10 to ("用户请求" to "INFO"), 16 to ("应用更新" to "INFO"), 0 to ("未知" to "WARN"))
        for ((reason, pair) in cases) {
            val r = reviewExit(mark, SystemExit(1500, 7, reason, 0, 102400, 204800), "")
            assertTrue(r.title.contains(pair.first)); assertEquals(pair.second, r.level)
            assertTrue(r.detail.contains("请求 #2")); assertTrue(r.detail.contains("PSS 100 MiB"))
        }
        assertTrue(reviewExit(mark.copy(crash = "java.lang.OutOfMemoryError"), null, "no record").title.contains("内存溢出"))
        assertEquals("WARN", reviewExit(mark, null, "unknown").level)
    }
    @Test fun signaledFatalSignalsAreNativeCrashNotNormalExit() {
        val mark = SessionMark(1000, 7, "v")
        // 真机 0.16.36 实证：reason=2 status=11(SIGSEGV)/7(SIGBUS) 曾误判正常。
        for ((signal, name) in mapOf(11 to "SIGSEGV", 7 to "SIGBUS", 6 to "SIGABRT")) {
            val r = reviewExit(mark, SystemExit(1500, 7, 2, signal), "")
            assertEquals("ERROR", r.level)
            assertTrue(r.title.contains("原生崩溃")); assertTrue(r.title.contains(name))
        }
        // 非致命信号（SIGKILL=9 系统回收、SIGTERM=15）仍是警告级终止。
        for (signal in listOf(9, 15)) {
            val r = reviewExit(mark, SystemExit(1500, 7, 2, signal), "")
            assertEquals("WARN", r.level); assertTrue(r.title.contains("终止信号"))
        }
    }
    @Test fun systemTraceKeepsFramesAndSignalsWhileDroppingPrivateStrings() {
        val trace = """
            signal 11 (SIGSEGV), code 1
            register x0 PRIVATE_TOKEN
            "main" prio=5 tid=1 Native
              at dev.yingzhou.app.player.ExoKernel.prepare(Source.kt:75)
              #00 pc 000001 /data/app/private/lib/arm64/libcodec.so (private-symbol)
              request https://test.invalid/?token=PRIVATE_TOKEN
        """.trimIndent()
        val summary = systemTraceSummary(trace.byteInputStream())
        assertTrue(summary.contains("SIGSEGV"))
        assertTrue(summary.contains("ExoKernel.prepare:75"))
        assertTrue(summary.contains("libcodec.so"))
        assertFalse(summary.contains("PRIVATE_TOKEN")); assertFalse(summary.contains("/data/"))
        assertFalse(summary.contains("private-symbol")); assertFalse(summary.contains("test.invalid"))
        assertTrue(systemTraceSummary(byteArrayOf(0, 1, 2, 3).inputStream()).contains("二进制"))
    }
    @Test fun redactionHasBoundedLongStackModeAndHidesSensitiveText() {
        val s = LogRedaction.text("Authorization: Bearer PRIVATE\nurl=https://a.invalid/p?token=PRIVATE\npath=/data/user/0/private\n" + "x".repeat(14000), 12000)
        assertFalse(s.contains("PRIVATE")); assertFalse(s.contains("/data/user")); assertEquals(12000, s.length)
        assertEquals(2400, LogRedaction.text("x".repeat(14000)).length)
    }
}
