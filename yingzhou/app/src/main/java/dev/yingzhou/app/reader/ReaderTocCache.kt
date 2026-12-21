package dev.yingzhou.app.reader

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 目录（TOC）落盘缓存：按 sourceId+bookId 哈希存线路与章节串
 * （vod_play_from / vod_play_url 原样，章节 token 内含定位信息）。
 * 详情页先显缓存目录秒开、断网重启仍可看目录并定位已缓存章；
 * 网络目录成功后覆盖。只存目录本身，不存 Cookie/请求头/账号信息。
 * 容量有界：单书 ≤4MiB、最多 200 本且总量 ≤64MiB，超限删最旧。
 */
class ReaderTocCache(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "reader_toc").apply { mkdirs() }

    data class Entry(val playFrom: String, val playUrl: String, val savedAtMs: Long)

    private fun file(sourceId: String, bookId: String): File {
        val raw = sourceId + "\u0000" + bookId
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it.toInt() and 255) } + ".json")
    }

    fun read(sourceId: String, bookId: String): Entry? {
        if (sourceId.isBlank() || bookId.isBlank()) return null
        val f = file(sourceId, bookId)
        return try {
            if (!f.isFile || f.length() == 0L || f.length() > MAX_BYTES) null else {
                val obj = JSONObject(f.readText(Charsets.UTF_8))
                val playUrl = obj.optString("playUrl")
                if (playUrl.isBlank()) { f.delete(); null }
                else Entry(obj.optString("playFrom"), playUrl, obj.optLong("savedAtMs"))
            }
        } catch (_: Exception) {
            runCatching { f.delete() }
            null
        }
    }

    fun write(sourceId: String, bookId: String, playFrom: String, playUrl: String) {
        try {
            if (sourceId.isBlank() || bookId.isBlank() || playUrl.isBlank()) return
            val body = JSONObject()
                .put("playFrom", playFrom)
                .put("playUrl", playUrl)
                .put("savedAtMs", System.currentTimeMillis())
                .toString()
            val bytes = body.toByteArray(Charsets.UTF_8)
            // 单书 4MiB 按最终 JSON 字节算（含 playFrom 与转义开销），中文目录不超读侧上限。
            if (bytes.size > MAX_WRITE_BYTES) return
            val target = file(sourceId, bookId)
            val tmp = File(dir, target.name + "." + System.nanoTime() + ".tmp")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true)
            } finally { tmp.delete() }
            prune()
        } catch (_: Exception) { /* 目录缓存失败不影响详情 */ }
    }

    fun clearBook(sourceId: String, bookId: String): Boolean =
        runCatching { file(sourceId, bookId).delete() }.getOrDefault(false)

    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
        // 条数+字节双控：单书 4MiB 时只控 200 本理论可达 800MB（filesDir
        // 系统不自动清）。从最旧删起，至少保留最新一本；淘汰只影响
        // 详情秒开，网络目录成功后会重写。
        var total = files.sumOf { it.length() }
        var remaining = files.size
        for (f in files.sortedBy { it.lastModified() }) {
            if (remaining <= 1) break
            if (remaining <= MAX_BOOKS && total <= MAX_TOTAL_BYTES) break
            val n = f.length()
            if (f.delete()) { total -= n; remaining-- }
        }
    }

    companion object {
        private const val MAX_WRITE_BYTES = 4 * 1024 * 1024
        private const val MAX_BYTES = 8_000_000L
        private const val MAX_BOOKS = 200
        private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
    }
}
