package dev.yingzhou.app.reader

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlin.coroutines.coroutineContext

/** Length-framed fields: raw URLs are never decoded, normalized or persisted as filenames. */
internal fun readerImageKey(vararg fields: String): String {
    val hash = MessageDigest.getInstance("SHA-256")
    fields.forEach { field ->
        val bytes = field.toByteArray(Charsets.UTF_8)
        hash.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array())
        hash.update(bytes)
    }
    return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

/** Android-free cache engine. Only successfully decoded, still-wanted results are committed. */
internal class ReaderImageCacheStore<T : Any>(
    private val directory: File,
    private val weight: (T) -> Long,
    private val bitmapLimit: Long = 28L * 1024 * 1024,
    private val byteLimit: Long = 12L * 1024 * 1024,
    private val diskLimit: Long = 96L * 1024 * 1024,
    private val ttlMs: Long = 7L * 24 * 60 * 60 * 1000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private data class Entry<T>(val value: T, val size: Long, val created: Long)
    private inner class Flight(var foreground: Boolean) {
        val callers = mutableSetOf<Job>()
        lateinit var task: Deferred<T>
    }
    private val lock = Any()
    // 负缓存：刚失败的图片短时不再重复请求（坏图在正文重组/翻页回来时
    // 反复打源站）；退避 30s 起翻倍封顶 10min，手动重试走 invalidate 清除。
    private data class Negative(val failures: Int, val untilMs: Long)
    private val negatives = LinkedHashMap<String, Negative>(16, .75f, true)
    private val values = LinkedHashMap<String, Entry<T>>(16, .75f, true)
    private val bytes = LinkedHashMap<String, Entry<ByteArray>>(16, .75f, true)
    private val flights = mutableMapOf<String, Flight>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = ImageRequestGate()
    private var initialized = false

    suspend fun get(key: String, foreground: Boolean = true,
        load: suspend () -> ByteArray, decode: (ByteArray) -> T): T = withContext(Dispatchers.IO) {
        require(key.matches(Regex("[a-f0-9]{64}")))
        coroutineContext.ensureActive()
        val caller = coroutineContext.job
        val flight = synchronized(lock) {
            values[key]?.let { e ->
                if (fresh(e.created)) return@withContext e.value
                values.remove(key)
            }
            negatives[key]?.let { n ->
                if (clock() < n.untilMs && flights[key] == null)
                    throw ReaderException("图片刚加载失败，稍后自动重试")
            }
            val f = flights[key] ?: Flight(foreground).also { f ->
                flights[key] = f
                f.task = scope.async(start = CoroutineStart.LAZY) {
                    try {
                        gate.run({ f.foreground }) {
                            coroutineContext.ensureActive()
                            val cached = synchronized(lock) { readBytes(key) }
                            val raw = cached?.first ?: load()
                            coroutineContext.ensureActive()
                            val decoded = try { decode(raw) } catch (e: Exception) {
                                synchronized(lock) { removeStored(key) }
                                throw e
                            }
                            val requestContext = currentCoroutineContext()
                            requestContext.ensureActive()
                            synchronized(lock) {
                                // A detached/cancelled request cannot publish to either cache tier.
                                if (flights[key] !== f || f.callers.none { it.isActive })
                                    throw CancellationException("图片请求已取消")
                                requestContext.ensureActive()
                                val created = cached?.second ?: clock()
                                if (cached == null) writeBytes(key, raw, created)
                                put(bytes, key, Entry(raw, raw.size.toLong(), created), byteLimit)
                                put(values, key, Entry(decoded, weight(decoded), created), bitmapLimit)
                                negatives.remove(key)
                            }
                            decoded
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        // 真失败（网络/解码）进负缓存；取消不记，免得用户
                        // 翻页离开一次就被退避挡住。
                        synchronized(lock) {
                            val failures = (negatives[key]?.failures ?: 0) + 1
                            var backoff = 30_000L
                            repeat((failures - 1).coerceIn(0, 10)) {
                                backoff = minOf(600_000L, backoff * 2)
                            }
                            negatives[key] = Negative(failures, clock() + backoff)
                            while (negatives.size > 512) negatives.remove(negatives.keys.first())
                        }
                        throw e
                    } finally {
                        synchronized(lock) { if (flights[key] === f) flights.remove(key) }
                    }
                }
            }
            f.foreground = f.foreground || foreground
            f.callers.add(caller)
            f
        }
        gate.changed()
        try { flight.task.start(); flight.task.await() }
        finally {
            synchronized(lock) {
                flight.callers.remove(caller)
                if (flight.callers.none { it.isActive } && !flight.task.isCompleted) {
                    if (flights[key] === flight) flights.remove(key)
                    flight.task.cancel()
                }
            }
        }
    }

    /** Explicit retry also cancels the old generation, preventing stale late commits. */
    fun invalidate(key: String) = synchronized(lock) {
        flights.remove(key)?.task?.cancel()
        values.remove(key)
        negatives.remove(key)
        removeStored(key)
    }

    /**
     * 优化56-路D：系统内存紧张时只清内存层（位图 28MB + 原始字节
     * 12MB 上限），磁盘层与负缓存保留——回阅读页从磁盘命中不重下，
     * 坏图退避也不被打断。在途请求不动，完成时回填内存层。
     * 已被 UI 持有的位图不回收（never recycle live Bitmaps 口径）。
     */
    fun trimMemory() = synchronized(lock) {
        values.clear()
        bytes.clear()
    }

    data class ClearResult(val removedBytes: Long, val remainingBytes: Long, val failedCount: Int)

    /** Detach every generation before cancelling. Retained UI bitmaps are never recycled. */
    fun clear(): ClearResult = synchronized(lock) {
        val detached = flights.values.toList()
        flights.clear()
        detached.forEach { it.task.cancel() }
        values.clear()
        bytes.clear()
        negatives.clear()
        var removed = 0L
        var remaining = 0L
        var failed = 0
        fun add(a: Long, b: Long) = if (Long.MAX_VALUE - a < b.coerceAtLeast(0)) Long.MAX_VALUE else a + b.coerceAtLeast(0)
        // Check each ancestor: a replaced spider_cache/reader directory must never be followed.
        fun safe(f: File): Boolean = try {
            val absolute = f.absoluteFile
            val parent = absolute.parentFile
            // Android may expose the trusted app sandbox through /data/data or /data/user/0.
            // Never allow aliases inside filesDir (notably spider_cache/reader_images_v1).
            val sandboxAlias = absolute.path == "/data/data" || absolute.path == "/data/user/0"
            sandboxAlias || parent == null || (safe(parent) && absolute.canonicalFile == File(parent.canonicalFile, absolute.name))
        } catch (_: Exception) { false }
        try {
            if (!safe(directory)) return@synchronized ClearResult(0, 0, 1)
            if (!directory.exists()) return@synchronized ClearResult(0, 0, 0)
            val files = directory.listFiles() ?: return@synchronized ClearResult(0, 0, 1)
            for (f in files) {
                if (f.extension !in setOf("img", "age", "part")) continue
                if (!safe(directory) || !safe(f) || !f.isFile) { failed++; continue }
                val size = f.length().coerceAtLeast(0)
                if (safe(f) && f.delete()) removed = add(removed, size)
                else if (f.exists()) { failed++; remaining = add(remaining, size) }
            }
        } catch (_: Exception) { failed++ }
        ClearResult(removed, remaining, failed)
    }

    private fun fresh(created: Long): Boolean = clock() - created in 0 until ttlMs
    private fun <V> put(map: LinkedHashMap<String, Entry<V>>, key: String, entry: Entry<V>, limit: Long) {
        map.remove(key)
        if (entry.size > limit || !fresh(entry.created)) return
        map[key] = entry
        var size = map.values.sumOf { it.size }
        val iterator = map.entries.iterator()
        while (size > limit && iterator.hasNext()) { size -= iterator.next().value.size; iterator.remove() }
    }
    private fun file(key: String) = File(directory, "$key.img")
    private fun stamp(key: String) = File(directory, "$key.age")
    private fun removeStored(key: String) {
        bytes.remove(key)
        file(key).delete(); stamp(key).delete()
    }
    private fun initialize() {
        if (initialized) return
        initialized = true
        directory.mkdirs()
        directory.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        trimDisk()
    }
    private fun created(key: String): Long = try { stamp(key).readText().toLong() } catch (_: Exception) { -1L }
    private fun readBytes(key: String): Pair<ByteArray, Long>? {
        bytes[key]?.let { if (fresh(it.created)) return it.value to it.created else bytes.remove(key) }
        return try {
            initialize()
            val f = file(key)
            val age = created(key)
            if (!fresh(age) || f.length() !in 1..minOf(diskLimit, 20L * 1024 * 1024)) {
                removeStored(key); null
            } else {
                val data = f.readBytes()
                f.setLastModified(clock())
                data to age
            }
        } catch (_: Exception) { removeStored(key); null }
    }
    private fun writeBytes(key: String, data: ByteArray, created: Long) {
        if (data.isEmpty() || data.size > diskLimit) return
        val part = File(directory, "$key.part")
        val agePart = File(directory, "$key.age.part")
        try {
            initialize()
            part.outputStream().use { it.write(data) }
            agePart.writeText(created.toString())
            if (!part.renameTo(file(key)) || !agePart.renameTo(stamp(key))) {
                removeStored(key); return
            }
            file(key).setLastModified(clock())
            trimDisk()
        } catch (_: Exception) { removeStored(key) }
        finally { part.delete(); agePart.delete() }
    }
    private fun trimDisk() {
        val files = directory.listFiles()?.filter { it.name.matches(Regex("[a-f0-9]{64}\\.img")) }.orEmpty()
        val valid = files.filter { f ->
            val key = f.name.removeSuffix(".img")
            if (!fresh(created(key))) { f.delete(); stamp(key).delete(); false } else true
        }.sortedBy { it.lastModified() }
        var size = valid.sumOf { it.length() + stamp(it.name.removeSuffix(".img")).length() }
        for (f in valid) {
            if (size <= diskLimit) break
            val age = stamp(f.name.removeSuffix(".img"))
            size -= f.length() + age.length()
            f.delete(); age.delete()
        }
        directory.listFiles()?.filter { it.name.endsWith(".age") && !file(it.name.removeSuffix(".age")).exists() }
            ?.forEach { it.delete() }
    }
    internal fun stats(): List<Int> = synchronized(lock) { listOf(values.size, bytes.size, flights.size) }
}
