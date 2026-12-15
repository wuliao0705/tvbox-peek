package dev.yingzhou.app.diagnostics

import android.content.Context
import android.os.Process
import dev.yingzhou.app.BuildConfig
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** A small per-process journal. The crash handler has no dependency on the normal log queue. */
internal object SessionDiagnostics {
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    @Volatile private var journal: SessionJournal? = null
    @Volatile private var enabled = false
    private val epoch = AtomicLong()
    private val gate = Any()
    private var lastState = "启动"
    private var lastStage = ""
    private var lastRequest = 0L
    private val ids = AtomicLong()
    @Volatile var playbackId = 0L
        private set
    fun request(): Long = ids.incrementAndGet()
    private fun fresh() = SessionMark(System.currentTimeMillis(), Process.myPid(), BuildConfig.VERSION_NAME)

    fun start(context: Context, record: Boolean): SessionMark? {
        val file = SessionJournal(File(context.filesDir, "diagnostics"))
        journal = file
        enabled = record
        val previous = if (record) file.begin(fresh()) else { file.stop(); null }
        val original = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(RecordingHandler(original, { thread, error ->
            synchronized(gate) {
                if (enabled) {
                    file.update(lastState, lastStage, lastRequest)
                    file.fatal(thread, error)
                }
            }
        }, { Process.killProcess(Process.myPid()); kotlin.system.exitProcess(10) }))
        return previous
    }
    fun reset(record: Boolean) = synchronized(gate) {
        enabled = false
        epoch.incrementAndGet()
        playbackId = 0
        lastState = "启动"; lastStage = ""; lastRequest = 0
        journal?.stop()
        if (record) journal?.begin(fresh())
        enabled = record
    }
    fun acknowledge(started: Long) = synchronized(gate) { journal?.acknowledge(started) }
    private fun update(state: String? = null, stage: String? = null, request: Long = 0, durable: Boolean = false) {
        val ticket = synchronized(gate) {
            if (!enabled) return
            if (state != null) lastState = state
            if (stage != null) { lastStage = stage; lastRequest = request }
            if (durable) {
                // A native crash has no Java handler. Make its preceding checkpoint durable.
                runCatching { journal?.update(lastState, lastStage, lastRequest, durable = true) }
                return
            }
            epoch.get()
        }
        writer.launch {
            synchronized(gate) {
                if (enabled && ticket == epoch.get()) runCatching {
                    journal?.update(lastState, lastStage, lastRequest)
                }
            }
        }
    }
    fun lifecycle(state: String) {
        if (!enabled) return
        update(state = state)
        AppLog.record("应用", state)
    }
    fun stage(title: String, request: Long, detail: String = "", level: String = "INFO") {
        if (!enabled) return
        runCatching {
            if (request > 0) playbackId = request
            val safe = LogRedaction.text(detail).take(150)
            val text = if (safe.isBlank()) title else "$title · $safe"
            update(stage = text, request = request, durable = title in setOf("准备播放器", "自动换集", "手动选集开始解析", "下一集开始解析"))
            val rt = Runtime.getRuntime()
            val heap = (rt.totalMemory() - rt.freeMemory()) / 1048576
            AppLog.record("换集", title, level, listOfNotNull(request.takeIf { it > 0 }?.let { "请求 #$it" },
                safe.takeIf { it.isNotBlank() }, "Java 堆 $heap/${rt.maxMemory()/1048576} MiB").joinToString(" · "))
        }
    }
}
