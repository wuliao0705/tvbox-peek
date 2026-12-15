package dev.yingzhou.app.data

import android.content.Context
import coil.imageLoader
import dev.yingzhou.app.reader.ReaderImageCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only rebuildable image/HTTP response caches. Never traverse spider_cache as a whole. */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
class AppCacheManager(context: Context) {
    private val app = context.applicationContext

    data class Size(val bytes: Long, val failedCount: Int = 0)
    data class ClearResult(val removedBytes: Long, val remainingBytes: Long, val failedCount: Int)

    suspend fun size(): Size = withContext(Dispatchers.IO) { mutex.withLock { measure() } }

    suspend fun clear(): ClearResult = withContext(Dispatchers.IO) {
        mutex.withLock {
            var removed = 0L
            var failed = 0
            // This also detaches shared reader requests under the store's own lock.
            val reader = ReaderImageCache.clear(File(app.filesDir, "spider_cache/reader_images_v1"))
            removed = add(removed, reader.removedBytes)
            failed += reader.failedCount
            try {
                val loader = app.imageLoader
                try { loader.memoryCache?.clear() } catch (_: Exception) { failed++ }
                loader.diskCache?.let { cache ->
                    val directory = cache.directory.toFile()
                    // Coil owns journal/editors. Never delete its files behind the live instance.
                    if (!allowedCoil(directory) || !safeTree(directory)) failed++
                    else {
                        val before = cache.size.coerceAtLeast(0)
                        try {
                            cache.clear()
                            val after = cache.size.coerceAtLeast(0)
                            removed = add(removed, (before - after).coerceAtLeast(0))
                        } catch (_: Exception) { failed++ }
                    }
                }
            } catch (_: Exception) { failed++ }
            val remaining = measure()
            ClearResult(removed, remaining.bytes, addFailures(failed, remaining.failedCount))
        }
    }

    private fun measure(): Size {
        val reader = readerFiles(delete = false)
        var total = reader.bytes
        var failed = reader.failedCount
        try {
            app.imageLoader.diskCache?.let { cache ->
                val directory = cache.directory.toFile()
                if (!allowedCoil(directory) || !safeTree(directory)) failed++
                else total = add(total, cache.size.coerceAtLeast(0))
            }
        } catch (_: Exception) { failed++ }
        return Size(total, failed)
    }

    private fun readerFiles(delete: Boolean): Size {
        val directory = File(app.filesDir, "spider_cache/reader_images_v1")
        var bytes = 0L
        var failed = 0
        try {
            if (!safe(directory)) return Size(0, 1)
            if (!directory.exists()) return Size(0)
            val files = directory.listFiles() ?: return Size(0, 1)
            for (file in files) {
                if (file.extension !in READER_TYPES) continue
                if (!safe(directory) || !safe(file) || !file.isFile) { failed++; continue }
                val length = file.length().coerceAtLeast(0)
                if (!delete) bytes = add(bytes, length)
                else if (safe(file) && file.delete()) bytes = add(bytes, length)
                else if (file.exists()) failed++
            }
        } catch (_: Exception) { failed++ }
        return Size(bytes, failed)
    }

    private fun allowedCoil(directory: File): Boolean {
        // Coil 2.7 default is cacheDir/image_cache; custom locations require an explicit review.
        return safe(app.cacheDir) && safe(directory) &&
            directory.absoluteFile in listOf(File(app.cacheDir, "image_cache").absoluteFile,
                File(app.cacheDir, "coil").absoluteFile)
    }

    private fun safeTree(directory: File): Boolean {
        if (!safe(directory)) return false
        if (!directory.exists()) return true
        if (!directory.isDirectory) return false
        val children = directory.listFiles() ?: return false
        for (child in children) {
            if (!safe(directory) || !safe(child)) return false
            if (child.isDirectory && !safeTree(child)) return false
            if (!child.isDirectory && !child.isFile) return false
        }
        return safe(directory)
    }

    /** Reject symlinks at every level, including an ancestor replaced since construction. */
    private fun safe(file: File): Boolean = try {
        val absolute = file.absoluteFile
        val parent = absolute.parentFile
        val sandboxAlias = absolute.path == "/data/data" || absolute.path == "/data/user/0"
        sandboxAlias || parent == null || (safe(parent) && absolute.canonicalFile == File(parent.canonicalFile, absolute.name))
    } catch (_: Exception) { false }

    companion object {
        private val mutex = Mutex()
        private val READER_TYPES = setOf("img", "age", "part")
        private fun add(a: Long, b: Long): Long {
            val positive = b.coerceAtLeast(0)
            return if (Long.MAX_VALUE - a < positive) Long.MAX_VALUE else a + positive
        }
        private fun addFailures(a: Int, b: Int) = if (Int.MAX_VALUE - a < b) Int.MAX_VALUE else a + b
    }
}
