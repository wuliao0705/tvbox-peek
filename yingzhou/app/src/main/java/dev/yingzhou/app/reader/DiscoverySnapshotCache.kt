package dev.yingzhou.app.reader

import dev.yingzhou.app.data.Vod
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 发现书单快照落盘：按 sourceId+category+selections 哈希存最近一次成功
 * 加载的书单（只存展示字段，不存请求头/actions/详情 HTML/播放串）。
 * 进程死亡或断网重启后先显上次书单再刷新，刷新失败保留并明示，
 * 不再白屏等网络。容量有界：单快照 ≤300 本、最多 24 份，超限删最旧；
 * 超过 7 天的快照不再恢复（源站书单早已变样，显旧的比空白更误导）。
 */
internal class DiscoverySnapshotCache(private val dir: File) {

    data class Snapshot(
        val sourceId: String,
        val category: String,
        val selections: Map<String, String>,
        val page: Int,
        val books: List<Vod>,
        val savedAtMs: Long,
    )

    private fun file(sourceId: String, category: String, selections: Map<String, String>): File {
        val framed = buildString {
            append(sourceId.length).append(':').append(sourceId)
            append(category.length).append(':').append(category)
            selections.toSortedMap().forEach { (k, v) ->
                append(k.length).append(':').append(k).append(v.length).append(':').append(v)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(framed.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it.toInt() and 255) } + ".json")
    }

    fun read(sourceId: String, category: String, selections: Map<String, String>,
        nowMs: Long = System.currentTimeMillis()): Snapshot? {
        if (sourceId.isBlank()) return null
        val f = file(sourceId, category, selections)
        return try {
            if (!f.isFile || f.length() == 0L || f.length() > MAX_BYTES) null else {
                val snapshot = decode(f.readText(Charsets.UTF_8))?.takeIf {
                    it.sourceId == sourceId && it.category == category &&
                        it.selections == selections && it.books.isNotEmpty() &&
                        nowMs - it.savedAtMs in 0..MAX_AGE_MS
                }
                // 损坏/过期/不匹配的快照删掉重建，不反复读毒缓存
                if (snapshot == null) f.delete()
                snapshot
            }
        } catch (_: Exception) {
            runCatching { f.delete() }
            null
        }
    }

    fun write(snapshot: Snapshot) {
        try {
            // 全空 ID 的书单编码后是空快照，写下去会覆盖之前可用的旧快照。
            if (snapshot.sourceId.isBlank() || snapshot.books.none { it.vodId.isNotBlank() }) return
            val body = encode(snapshot)
            val bytes = body.toByteArray(Charsets.UTF_8)
            // 读侧限字节、写侧只限字符时中文快照能写不能读，两侧同口径校验。
            if (body.length > MAX_CHARS || bytes.size > MAX_BYTES) return
            dir.mkdirs()
            val target = file(snapshot.sourceId, snapshot.category, snapshot.selections)
            val tmp = File(dir, target.name + "." + System.nanoTime() + ".tmp")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true) }
            } finally { tmp.delete() }
            prune()
        } catch (_: Exception) { /* 快照失败不影响发现 */ }
    }

    private fun prune() {
        val files = dir.listFiles { f -> f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_SNAPSHOTS) return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_SNAPSHOTS)
            .forEach { it.delete() }
    }

    companion object {
        const val MAX_BOOKS = 300
        const val MAX_SNAPSHOTS = 24
        const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_CHARS = 2_000_000
        private const val MAX_BYTES = 4_000_000L
        private const val CONTENT_CHARS = 600

        /** 纯编解码（可单测）：展示字段子集，简介截断，绝不写请求头与脚本。 */
        fun encode(snapshot: Snapshot): String {
            val books = JSONArray()
            snapshot.books.filter { it.vodId.isNotBlank() }.distinctBy { it.vodId }
                .take(MAX_BOOKS).forEach { vod ->
                    books.put(JSONObject()
                        .put("id", vod.vodId).put("name", vod.vodName)
                        .put("pic", vod.vodPic).put("remarks", vod.vodRemarks)
                        .put("year", vod.vodYear).put("area", vod.vodArea)
                        .put("type", vod.typeName)
                        .put("content", vod.vodContent.take(CONTENT_CHARS))
                        .put("contentType", vod.contentType)
                        .put("author", vod.author).put("latest", vod.latest)
                        .put("wordCount", vod.wordCount).put("updateTime", vod.updateTime))
                }
            val selections = JSONObject()
            snapshot.selections.forEach { (k, v) -> selections.put(k, v) }
            return JSONObject()
                .put("v", 1).put("sourceId", snapshot.sourceId)
                .put("category", snapshot.category).put("selections", selections)
                .put("page", snapshot.page.coerceAtLeast(0))
                .put("savedAtMs", snapshot.savedAtMs).put("books", books)
                .toString()
        }

        fun decode(text: String): Snapshot? = try {
            val obj = JSONObject(text)
            if (obj.optInt("v") != 1) null else {
                val selectionsObj = obj.optJSONObject("selections") ?: JSONObject()
                val selections = selectionsObj.keys().asSequence()
                    .associateWith { selectionsObj.optString(it) }
                val array = obj.optJSONArray("books") ?: JSONArray()
                val books = (0 until minOf(array.length(), MAX_BOOKS)).mapNotNull { i ->
                    val row = array.optJSONObject(i) ?: return@mapNotNull null
                    val id = row.optString("id")
                    if (id.isBlank()) null else Vod(
                        vodId = id, vodName = row.optString("name"),
                        vodPic = row.optString("pic"), vodRemarks = row.optString("remarks"),
                        vodYear = row.optString("year"), vodArea = row.optString("area"),
                        typeName = row.optString("type"), vodContent = row.optString("content"),
                        contentType = row.optString("contentType"),
                        author = row.optString("author"), latest = row.optString("latest"),
                        wordCount = row.optString("wordCount"),
                        updateTime = row.optString("updateTime"))
                }.distinctBy { it.vodId }
                Snapshot(obj.optString("sourceId"), obj.optString("category"), selections,
                    obj.optInt("page").coerceAtLeast(0), books, obj.optLong("savedAtMs"))
            }
        } catch (_: Exception) { null }
    }
}
