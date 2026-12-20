package dev.yingzhou.app.diagnostics

import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream
import io.legado.app.utils.fromJsonSafe


/** A tiny independent write path. Never waits for the events queue or takes its monitor. */
internal data class SessionMark(
    val started: Long, val pid: Int, val version: String, val updated: Long = started,
    val state: String = "启动", val stage: String = "", val requestId: Long = 0,
    val crash: String = ""
)

internal class SessionJournal(private val dir: File) {
    private val file = File(dir, "session.json")
    private val tmp = File(dir, "session.tmp")
    private val gson = Gson()
    private var active: SessionMark? = null
    private var pendingRecovery: SessionMark? = null

    private val previousFile = File(dir, "previous.json")
    private fun read(target: File): SessionMark? = runCatching {
        if (target.length() !in 1..32768L) null
        else gson.fromJsonSafe(target.readText(), SessionMark::class.java)
            ?.takeIf {
                it.pid > 0 && it.started > 0 && it.updated >= it.started &&
                    it.version != null && it.state != null && it.stage != null && it.crash != null &&
                    it.version.length <= 40 && it.state.length <= 32 &&
                    it.stage.length <= 240 && it.crash.length <= 9000
            }
    }.getOrNull()

    @Synchronized fun begin(mark: SessionMark): SessionMark? {
        val pending = read(previousFile)
        val current = read(file)
        // Keep unreported evidence across a second crash during startup. Prefer a newly
        // recorded fatal over a nonfatal pending session, otherwise retain pending first.
        val previous = if (pending != null && (pending.crash.isNotBlank() || current?.crash.isNullOrBlank())) pending else current
        if (previous != null && !write(previousFile, File(dir, "previous.tmp"), previous, true)) {
            // Preserve the old session file when making the recovery copy failed.
            pendingRecovery = previous
            active = mark
            return previous
        }
        pendingRecovery = null
        if (!save(mark, true)) active = mark
        return previous
    }

    @Synchronized fun acknowledge(started: Long) {
        if (pendingRecovery?.started == started) pendingRecovery = null
        if (read(previousFile)?.started == started) {
            previousFile.delete(); File(dir, "previous.tmp").delete()
        }
        if (active?.started != started && read(file)?.started == started) file.delete()
    }

    @Synchronized fun stop() {
        pendingRecovery = null
        active = null
        runCatching { file.delete(); tmp.delete(); previousFile.delete(); File(dir, "previous.tmp").delete() }
    }

    @Synchronized fun update(state: String? = null, stage: String? = null, requestId: Long = 0, durable: Boolean = false) {
        val old = active ?: return
        if (old.crash.isNotEmpty()) return
        save(old.copy(updated = now(old), state = state ?: old.state, stage = stage?.take(240) ?: old.stage,
            requestId = if (stage == null) old.requestId else requestId), durable)
    }

    @Synchronized fun fatal(thread: Thread, error: Throwable) {
        val old = active ?: return
        if (old.crash.isNotEmpty()) return
        val detail = runCatching { stackSummary(thread, error) }.getOrElse { error.javaClass.name.take(160) }
        save(old.copy(updated = now(old), crash = detail), true)
    }

    private fun now(mark: SessionMark) = maxOf(mark.started, System.currentTimeMillis())
    private fun save(mark: SessionMark, sync: Boolean): Boolean {
        pendingRecovery?.let { previous ->
            if (!write(previousFile, File(dir, "previous.tmp"), previous, true)) return false
            pendingRecovery = null
        }
        val saved = write(file, tmp, mark, sync)
        // A failed fatal write is retryable; never latch an unwritten crash in memory.
        if (saved) active = mark
        return saved
    }
    private fun write(target: File, stage: File, mark: SessionMark, sync: Boolean): Boolean = runCatching {
        dir.mkdirs()
        FileOutputStream(stage).use { out ->
            out.write(gson.toJson(mark).toByteArray())
            if (sync) out.fd.sync()
        }
        check(stage.renameTo(target))
    }.isSuccess

}

/** Messages, file names and arbitrary thread names can contain signed URLs or headers. */
internal fun stackSummary(thread: Thread, failure: Throwable): String {
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    val causes = ArrayList<Throwable>()
    var next: Throwable? = failure
    while (next != null && causes.size < 48 && seen.add(next)) { causes += next; next = next.cause }
    val selected = if (causes.size <= 8) causes else causes.take(4) + causes.takeLast(4)
    val output = buildString {
        append(if (thread.name == "main") "main" else "worker").append('#').append(thread.id)
        fun appendError(e: Throwable, prefix: String) {
            append("\n").append(prefix).append(e.javaClass.name.take(150))
            e.stackTrace.take(12).forEach { frame ->
                append("\n  ").append(frame.className.take(100)).append('.').append(frame.methodName.take(60))
                append(':').append(frame.lineNumber)
            }
        }
        // Root first so bounded display cannot hide an OOM behind many wrappers.
        selected.asReversed().forEachIndexed { index, error ->
            appendError(error, if (index == 0 && causes.size > 1) "根因 · " else "")
            error.suppressed.take(2).forEach { appendError(it, "附带异常 · ") }
        }
    }
    return LogRedaction.text(output, 8800)
}

internal class RecordingHandler(
    private val original: Thread.UncaughtExceptionHandler?,
    private val write: (Thread, Throwable) -> Unit,
    private val terminate: () -> Unit,
    /** 返回 true 表示已安排错误恢复页，随后直接终止本进程，不再走系统崩溃对话框。 */
    private val recover: ((Thread, Throwable) -> Boolean)? = null,
) : Thread.UncaughtExceptionHandler {
    private val handling = ThreadLocal<Boolean>()
    override fun uncaughtException(thread: Thread, failure: Throwable) {
        if (handling.get() == true) return
        handling.set(true)
        try {
            runCatching { write(thread, failure) }
            if (recover != null && runCatching { recover(thread, failure) }.getOrDefault(false)) {
                terminate()
            } else if (original == null || original === this) terminate()
            else try { original.uncaughtException(thread, failure) } catch (_: Throwable) { terminate() }
        } finally { handling.remove() }
    }
}
