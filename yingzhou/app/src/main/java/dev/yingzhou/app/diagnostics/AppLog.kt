package dev.yingzhou.app.diagnostics

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import dev.yingzhou.app.data.getBooleanSafe
import dev.yingzhou.app.data.getStringSafe

/** App-owned bounded diagnostics; every storage/export boundary sanitizes again. */
data class LogEntry(val id: Long, val time: Long, val level: String, val category: String,
    val title: String, val detail: String = "", val method: String = "", val address: String = "",
    val status: Int = 0, val elapsedMs: Long = 0)
object AppLog {
    private const val MAX_ROWS = 1600
    private val categories = setOf("上次退出", "换集", "应用", "源调用", "播放", "阅读", "图片", "搜索", "弹幕", "接口", "网络", "导入", "收藏", "缓存", "推送", "性能")
    private val levels = setOf("INFO", "WARN", "ERROR", "DEBUG")
    private val methods = setOf("GET", "HEAD", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
    private val ids = AtomicLong(System.currentTimeMillis())
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries = _entries.asStateFlow()
    private val _enabled = MutableStateFlow(true)
    val enabled = _enabled.asStateFlow()
    /** 已知类别（UI 筛选芯片数据源，与 sanitize 白名单同源，不另维护一份）。 */
    val knownCategories: List<String> = categories.toList()
    /** 记录级别门槛：低于此级别不落盘，默认 DEBUG 全记；调高可减少噪音与写入。 */
    private val _minLevel = MutableStateFlow(LogLevel.DEBUG)
    val minLevel = _minLevel.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var flushJob: Job? = null
    // 待发布队列：record() 只入队（O(1)），合并后批量发 StateFlow。
    // 此前每条日志都全量拷贝最多 1600 条列表并发射，海报墙一屏几十张图
    // 就是几十次拷贝+订阅者重组，滚动热路径上纯属浪费。
    private val pending = ArrayDeque<LogEntry>()
    private var publishJob: Job? = null
    private var epoch = 0L
    private val highFreqCategories = setOf("图片", "播放", "源调用", "接口")
    private val highFreqWindow = mutableMapOf<String, LongArray>() // cat -> [windowStartMs, count]
    @Synchronized private fun allowHighFreq(category: String): Boolean {
        val now = System.currentTimeMillis()
        val slot = highFreqWindow.getOrPut(category) { longArrayOf(now, 0) }
        if (now - slot[0] >= 60_000L) { slot[0] = now; slot[1] = 0 }
        if (slot[1] >= 60) return false
        slot[1]++
        return true
    }
    @Volatile private var app: Context? = null
    @Synchronized fun init(context: Context) {
        if (app != null) return
        app = context.applicationContext
        _enabled.value = runCatching { context.getSharedPreferences("app-log", Context.MODE_PRIVATE).getBooleanSafe("enabled", true) }.getOrDefault(true)
        _minLevel.value = runCatching {
            LogLevel.parse(context.getSharedPreferences("app-log", Context.MODE_PRIVATE).getStringSafe("minLevel", "DEBUG") ?: "DEBUG")
        }.getOrDefault(LogLevel.DEBUG)
        val started = System.currentTimeMillis()
        val previous = runCatching { SessionDiagnostics.start(context.applicationContext, _enabled.value) }.getOrNull()
        val loadingEpoch = epoch
        scope.launch {
            val old = runCatching {
                val target = file()
                if (target == null || !target.isFile || target.length() > 1024 * 1024) emptyList()
                else target.useLines { lines -> lines.take(MAX_ROWS * 2).mapNotNull(::decode).toList().takeLast(MAX_ROWS) }
            }.getOrDefault(emptyList())
            val mark = previous ?: old.lastOrNull { it.title == "应用启动" && it.category == "应用" && it.time < started }
                ?.let { SessionMark(it.time, 0, "旧版", old.last().time.coerceAtLeast(it.time), "旧版日志") }
            val report = if (_enabled.value && mark != null) previousExit(context, mark, started) else null
            synchronized(this@AppLog) {
                if (epoch == loadingEpoch) {
                    publishLocked()
                    val prior = old.distinctBy { it.id }
                    val live = _entries.value
                    ids.updateAndGet { current -> maxOf(current, prior.maxOfOrNull { it.id } ?: current,
                        live.maxOfOrNull { it.id } ?: current) }
                    val used = prior.mapTo(HashSet()) { it.id }
                    val merged = live.map { entry ->
                        if (used.add(entry.id)) entry else entry.copy(id = ids.incrementAndGet()).also { used.add(it.id) }
                    }
                    cache.clear()
                    _entries.value = (prior + merged).takeLast(MAX_ROWS)
                    if (report != null) record("上次退出", report.title, report.level, report.detail)
                    record("应用", "应用启动", detail = "映舟 ${dev.yingzhou.app.BuildConfig.VERSION_NAME} · Android API ${android.os.Build.VERSION.SDK_INT}")
                }
            }
            if (report != null && persist(loadingEpoch)) previous?.let { SessionDiagnostics.acknowledge(it.started) }
        }
    }
    @Synchronized fun setEnabled(value: Boolean) {
        if (_enabled.value == value) return
        SessionDiagnostics.reset(value)
        _enabled.value = value
        app?.getSharedPreferences("app-log", Context.MODE_PRIVATE)?.edit()?.putBoolean("enabled", value)?.apply()
    }
    @Synchronized fun setMinLevel(value: LogLevel) {
        if (_minLevel.value == value) return
        _minLevel.value = value
        app?.getSharedPreferences("app-log", Context.MODE_PRIVATE)?.edit()?.putString("minLevel", value.name)?.apply()
    }
    fun record(category: String, title: String, level: String = "INFO", detail: String = "",
        method: String = "", url: String = "", status: Int = 0, elapsedMs: Long = 0) {
        if (!_enabled.value) return
        // 级别门槛：低于门槛直接丢弃不落盘；「上次退出」报告是诊断证据，永远保留。
        if (category != "上次退出" && LogLevel.parse(level).rank < _minLevel.value.rank) return
        // 高频类别 INFO 采样：图片/播放分片/源调用每分钟最多记 60 条，
        // 超出丢弃计数，避免日志队列与落盘被海报墙/HLS 分片打满。
        if (level.equals("INFO", true) && category in highFreqCategories && !allowHighFreq(category)) return
        val safe = sanitize(LogEntry(0, System.currentTimeMillis(), level, category,
            title, detail, method, url, status, elapsedMs))
        synchronized(this) {
            if (!_enabled.value) return
            pending.addLast(safe.copy(id = ids.incrementAndGet()))
            // 攒满一批或重要条目立即发布；其余 300ms 合并一次，
            // 日志页观感无差，热路径从每条一次全量拷贝降到每批一次。
            if (pending.size >= 64 || category == "上次退出" || safe.level == "ERROR") {
                publishLocked()
            } else if (publishJob == null) {
                val publishEpoch = epoch
                publishJob = scope.launch {
                    delay(300)
                    synchronized(this@AppLog) {
                        publishJob = null
                        if (epoch == publishEpoch) publishLocked()
                    }
                }
            }
            schedulePersistLocked()
        }
    }
    /** 调用方须持有 this 锁。把待发布队列并入 entries 并截断到上限。 */
    private fun publishLocked() {
        if (pending.isEmpty()) return
        val list = _entries.value + pending
        pending.clear()
        // Keep the last exit report reachable even during lengthy HLS sessions.
        val report = list.lastOrNull { it.category == "上次退出" }
        _entries.value = if (list.size > MAX_ROWS && report != null && report !in list.takeLast(MAX_ROWS))
            listOf(report) + list.takeLast(MAX_ROWS - 1) else list.takeLast(MAX_ROWS)
    }
    /** 调用方须持有 this 锁。落盘防抖 5s（旧 600ms 整文件重写在 HLS 播放时近乎持续 IO），发布与落盘共用同一节奏。 */
    private fun schedulePersistLocked() {
        val writeEpoch = epoch
        if (flushJob == null) flushJob = scope.launch {
            delay(5_000)
            synchronized(this@AppLog) {
                if (epoch != writeEpoch) return@launch
                flushJob = null
                publishLocked()
            }
            persist(writeEpoch)
        }
    }
    /** 导出/读取前先把待发布队列并入，保证看到的是完整日志。 */
    fun flushPending() = synchronized(this) { publishLocked() }
    fun clear() {
        synchronized(this) {
            epoch++
            SessionDiagnostics.reset(_enabled.value)
            flushJob?.cancel(); flushJob = null
            publishJob?.cancel(); publishJob = null
            pending.clear()
            _entries.value = emptyList()
            // Epoch gates any in-flight rename. Remove persisted evidence before returning.
            file()?.let { target ->
                check((!target.exists() || target.delete()) &&
                    File(target.parentFile, "events.tmp").let { !it.exists() || it.delete() }) { "日志清理失败，请重试" }
            }
            scope.launch { cache.clear() }
        }
    }
    fun bytes(): Long = file()?.length() ?: 0L
    fun export(rows: List<LogEntry>? = null): String {
        if (rows == null) flushPending()
        return (rows ?: _entries.value).joinToString("\n") { encode(it).toString() }
    }
    /** 人读诊断报告（报告头+诊断摘要+明细），给人看/发给开发者；JSONL 仍走 export()。 */
    fun exportReadable(rows: List<LogEntry>? = null, filterDesc: String = "全部"): String {
        if (rows == null) flushPending()
        return LogExport.readable(rows ?: _entries.value, "映舟 ${dev.yingzhou.app.BuildConfig.VERSION_NAME}", filterDesc)
    }
    private fun file(): File? = app?.let { File(it.filesDir, "diagnostics/events.jsonl") }
    private fun persist(writeEpoch: Long): Boolean {
        val rows = synchronized(this) { if (epoch != writeEpoch) return false else _entries.value }
        val target = file() ?: return false
        target.parentFile?.mkdirs()
        return runCatching {
            val pin = rows.lastOrNull { it.category == "上次退出" }
            var bytes = 0
            val keep = HashSet<Long>()
            val parts = java.util.ArrayDeque<String>()
            val pinned = pin?.let { serialized(it) }
            if (pinned != null) bytes += pinned.size
            for (e in rows.asReversed()) {
                if (e === pin) { parts.addFirst(pinned!!.text); keep.add(e.id); continue }
                val line = serialized(e)
                bytes += line.size
                if (bytes > 768 * 1024) break
                parts.addFirst(line.text); keep.add(e.id)
            }
            if (pin != null && pin.id !in keep) { parts.addFirst(pinned!!.text); keep.add(pin.id) }
            cache.keys.retainAll(keep)
            // One monitor covers stage creation/write/rename and clear. A retired persist
            // can neither recreate events.tmp nor rename old content after clear returns.
            synchronized(this) {
                if (epoch != writeEpoch) return false
                val stage = File(target.parentFile, "events.tmp")
                java.io.FileOutputStream(stage).use { out ->
                    val writer = out.bufferedWriter()
                    parts.forEach { writer.append(it).append('\n') }
                    writer.flush()
                    if (pin != null) out.fd.sync()
                }
                check(stage.renameTo(target))
                true
            }
        }.getOrDefault(false)
    }
    private class Line(val text: String, val size: Int)
    private val cache = mutableMapOf<Long, Line>()
    private fun serialized(row: LogEntry) = cache.getOrPut(row.id) {
        val text = encode(row).toString()
        Line(text, text.toByteArray().size + 1)
    }
    private fun sanitize(e: LogEntry) = e.copy(
        level = e.level.uppercase().takeIf { it in levels } ?: "INFO",
        category = e.category.takeIf { it in categories } ?: "其他",
        title = LogRedaction.text(e.title), detail = LogRedaction.text(e.detail, if (e.category == "上次退出") 12_000 else 2400),
        method = e.method.uppercase().takeIf { it in methods }.orEmpty(),
        address = if (e.address.isBlank()) "" else LogRedaction.address(e.address),
        elapsedMs = e.elapsedMs.coerceAtLeast(0))
    private fun encode(raw: LogEntry): JSONObject {
        val e = sanitize(raw)
        return JSONObject().put("id", e.id).put("time", e.time).put("level", e.level)
            .put("category", e.category).put("title", e.title).put("detail", e.detail).put("method", e.method)
            .put("address", e.address).put("status", e.status).put("elapsedMs", e.elapsedMs)
    }
    private fun decode(raw: String): LogEntry? = runCatching { val j = JSONObject(raw)
        sanitize(LogEntry(j.getLong("id"), j.getLong("time"), j.optString("level"), j.optString("category"),
            j.optString("title"), j.optString("detail"), j.optString("method"), j.optString("address"),
            j.optInt("status"), j.optLong("elapsedMs"))) }.getOrNull()
}
