package dev.yingzhou.app.reader.sync

import android.content.Context
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.parseReadingJson
import dev.yingzhou.app.reader.local.LocalBookStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import dev.yingzhou.app.data.getStringSafe

/**
 * 完整备份档（本地文件）：在安全档（书架+进度+偏好）之上加书源 JSON、
 * 书签、替换规则、本地书清单。永不含 Cookie/密码/登录信息——书源定义
 * 导出前剥离凭据类字段。恢复前自动留快照，失败可回滚到恢复前状态。
 * 完整档只走本地文件，不上 WebDAV（书源脚本不默认离开设备）。
 */
object FullBackupCodec {
    const val FORMAT = "yingzhou-reading-full"
    const val VERSION = 1
    const val MAX_BYTES = 64 * 1024 * 1024
    private const val MAX_SOURCES = 3000
    private const val MAX_SOURCE_CHARS = 8 * 1024 * 1024

    data class Preview(
        val createdAt: Long, val books: Int, val sources: Int,
        val bookmarkBooks: Int, val replaceRules: Int, val localBooks: Int,
    )

    data class Data(
        val createdAt: Long,
        val base: ByteArray,
        val sources: List<String>,
        val bookmarks: Map<String, String>,
        val replaceRules: String,
        val localBooks: List<JSONObject>,
    )

    private val credentialKey = Regex(
        "(?i)cookie|password|passwd|authorization|access[_-]?token|refresh[_-]?token|logininfo|loginheader")

    /** 剥离书源定义里的凭据类字段（含 header JSON 字符串内的同名字段）。 */
    fun stripCredentials(definition: JSONObject): JSONObject {
        val out = JSONObject()
        for (key in definition.keys()) {
            if (credentialKey.containsMatchIn(key)) continue
            val value = definition.opt(key)
            out.put(key, when {
                key.equals("header", true) && value is String -> stripHeaderString(value)
                value is JSONObject -> stripCredentials(value)
                else -> value
            })
        }
        return out
    }

    private fun stripHeaderString(header: String): String {
        val parsed = runCatching { JSONObject(header) }.getOrNull() ?: return header
        val out = JSONObject()
        for (key in parsed.keys()) {
            if (!credentialKey.containsMatchIn(key)) out.put(key, parsed.opt(key))
        }
        return out.toString()
    }

    fun assemble(
        base: ByteArray,
        sourceDefinitions: List<String>,
        bookmarks: Map<String, String>,
        replaceRules: String,
        localBooks: List<JSONObject>,
        now: Long,
    ): ByteArray {
        ReadingBackupCodec.preview(base) // 安全档先自校验
        val sources = JSONArray()
        sourceDefinitions.take(MAX_SOURCES).forEach { raw ->
            require(raw.length <= MAX_SOURCE_CHARS) { "单个书源过大，无法进完整备份" }
            sources.put(stripCredentials(JSONObject(raw)))
        }
        val bookmarkObject = JSONObject()
        bookmarks.entries.take(5000).forEach { (key, value) ->
            if (key.startsWith("bookmarks_") && value.length <= 512 * 1024)
                bookmarkObject.put(key, value)
        }
        val root = JSONObject()
            .put("format", FORMAT).put("version", VERSION).put("createdAt", now)
            .put("base", JSONObject(String(base, Charsets.UTF_8)))
            .put("sources", sources)
            .put("bookmarks", bookmarkObject)
            .put("replaceRules", replaceRules.take(1024 * 1024))
            .put("localBooks", JSONArray(localBooks.take(5000)))
        val bytes = root.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_BYTES) { "完整备份超过 64 MiB" }
        decode(bytes) // 导出即自校验，坏档不出门
        return bytes
    }

    fun decode(bytes: ByteArray): Data {
        require(bytes.size in 1..MAX_BYTES) { "完整备份为空或超过 64 MiB" }
        val root = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }
            .getOrElse { throw IllegalArgumentException("完整备份不是有效 JSON") }
        require(root.optString("format") == FORMAT && root.optInt("version") == VERSION) {
            "不支持的完整备份格式"
        }
        val createdAt = root.optLong("createdAt")
        require(createdAt in 1..(System.currentTimeMillis() + 24 * 60 * 60 * 1000L)) {
            "完整备份日期无效"
        }
        val baseObject = root.optJSONObject("base")
            ?: throw IllegalArgumentException("完整备份缺少书架部分")
        val base = baseObject.toString().toByteArray(Charsets.UTF_8)
        ReadingBackupCodec.preview(base)
        val sourceArray = root.optJSONArray("sources") ?: JSONArray()
        require(sourceArray.length() <= MAX_SOURCES) { "完整备份书源过多" }
        val sources = (0 until sourceArray.length()).map { i ->
            val definition = sourceArray.optJSONObject(i)
                ?: throw IllegalArgumentException("完整备份含无效书源")
            // 恢复侧再剥一次：外部构造的档也不能把凭据塞进来。
            stripCredentials(definition).toString()
                .also { require(it.length <= MAX_SOURCE_CHARS) { "完整备份单个书源过大" } }
        }
        val bookmarkObject = root.optJSONObject("bookmarks") ?: JSONObject()
        require(bookmarkObject.length() <= 5000) { "完整备份书签过多" }
        val bookmarks = bookmarkObject.keys().asSequence()
            .filter { it.startsWith("bookmarks_") }
            .associateWith { bookmarkObject.optString(it).take(512 * 1024) }
        val localArray = root.optJSONArray("localBooks") ?: JSONArray()
        require(localArray.length() <= 5000) { "完整备份本地书清单过长" }
        val localBooks = (0 until localArray.length()).mapNotNull { localArray.optJSONObject(it) }
        return Data(createdAt, base, sources, bookmarks,
            root.optString("replaceRules").take(1024 * 1024), localBooks)
    }

    fun preview(bytes: ByteArray): Preview {
        val data = decode(bytes)
        val base = ReadingBackupCodec.preview(data.base)
        val replaceCount = data.replaceRules.lines().count { it.isNotBlank() }
        return Preview(data.createdAt, base.books, data.sources.size,
            data.bookmarks.size, replaceCount, data.localBooks.size)
    }
}

class FullBackupService(context: Context) {
    private val app = context.applicationContext
    private val base = ReadingBackupService(app)

    suspend fun export(): ByteArray = withContext(Dispatchers.IO) {
        val definitions = LegadoStore.records().values.map { it.json }
        val tools = app.getSharedPreferences("reader_tools_v1", Context.MODE_PRIVATE)
        val bookmarks = tools.all.entries
            .filter { it.key.startsWith("bookmarks_") && it.value is String }
            .associate { it.key to it.value as String }
        val localBooks = LocalBookStore.list(app).map { book ->
            JSONObject().put("id", book.id).put("title", book.title)
                .put("author", book.author).put("format", book.format)
                .put("fileName", book.fileName).put("chapters", book.chapters.size)
        }
        FullBackupCodec.assemble(base.exportBackup(), definitions, bookmarks,
            tools.getStringSafe("replace_rules", null).orEmpty(), localBooks,
            System.currentTimeMillis())
    }

    data class RestoreReport(
        val sourcesAdded: Int, val sourcesSkipped: Int, val booksAdded: Int,
        val booksUpdated: Int, val bookmarkBooks: Int, val localMissing: Int,
        val snapshotPath: String,
    )

    /**
     * 恢复：先把当前状态导出为快照落盘，再依次恢复书源（逐个解析合并，
     * 保 enabled 声明）、书签/替换（合并，不删本地独有）、书架进度。
     * 任一步失败抛错且快照保留，可用快照档再次恢复回滚。
     * 本地书只核对清单：文件本体不在备份内，缺失如实计数提示重新导入。
     */
    suspend fun restore(bytes: ByteArray): RestoreReport = withContext(Dispatchers.IO) {
        val data = FullBackupCodec.decode(bytes) // 全部校验完才动本地
        val snapshotDir = File(app.filesDir, "backup_snapshots").apply { mkdirs() }
        val snapshot = File(snapshotDir, "before-restore-${System.currentTimeMillis()}.json")
        snapshot.writeBytes(export())
        // 只留最近 3 份快照
        snapshotDir.listFiles()?.sortedByDescending { it.lastModified() }
            ?.drop(3)?.forEach { it.delete() }

        var sourcesAdded = 0; var sourcesSkipped = 0
        val records = data.sources.mapNotNull { raw ->
            runCatching { parseReadingJson(raw).rows.single() }.getOrNull()
                .also { if (it == null) sourcesSkipped++ }
        }
        if (records.isNotEmpty()) {
            LegadoStore.merge(records, group = "", keepNames = true)
            sourcesAdded = records.size
        }
        val tools = app.getSharedPreferences("reader_tools_v1", Context.MODE_PRIVATE)
        val editor = tools.edit()
        data.bookmarks.forEach { (key, value) ->
            // 本地已有书签的书不覆盖，避免恢复冲掉更新的书签。
            if (!tools.contains(key)) editor.putString(key, value)
        }
        if (data.replaceRules.isNotBlank() && tools.getStringSafe("replace_rules", null).isNullOrBlank())
            editor.putString("replace_rules", data.replaceRules)
        check(editor.commit()) { "书签/替换恢复写入失败；恢复前快照已保留" }

        val shelfResult = base.restore(data.base)
        val localIds = LocalBookStore.list(app).map { it.id }.toSet()
        val localMissing = data.localBooks.count { it.optString("id") !in localIds }
        RestoreReport(sourcesAdded, sourcesSkipped, shelfResult.added,
            shelfResult.updated, data.bookmarks.size, localMissing, snapshot.absolutePath)
    }
}
