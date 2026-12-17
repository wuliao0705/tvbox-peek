package dev.yingzhou.app.reader.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SourceSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * 本地书库：SAF 导入的 TXT/EPUB 复制进私有目录，索引落盘（章节偏移/entry
 * 一并保存，重启不重解析）。书架以 kind=LOCAL 入架，章节 token 为
 * local://<bookId>/<index>，正文由 ReaderRepository 本地读取。
 */
object LocalBookStore {
    const val KIND = "LOCAL"
    const val SOURCE_PREFIX = "local:"

    data class LocalBook(
        val id: String,
        val title: String,
        val author: String,
        val format: String, // txt / epub
        val fileName: String,
        val coverPath: String,
        val addedAt: Long,
        val chapters: List<LocalBookRules.ChapterRef>,
    )

    @Volatile private var cache: Map<String, LocalBook>? = null
    @Volatile private var textCache: Pair<String, String>? = null
    @Volatile private var epubCache: Pair<String, Map<String, ByteArray>>? = null

    private fun dir(context: Context) = File(context.applicationContext.filesDir, "local_books")
    private fun indexFile(context: Context) = File(dir(context), "index_v1.json")

    @Synchronized
    fun list(context: Context): List<LocalBook> = load(context).values.sortedByDescending { it.addedAt }

    @Synchronized
    fun find(context: Context, id: String): LocalBook? = load(context)[id]

    private fun load(context: Context): Map<String, LocalBook> {
        cache?.let { return it }
        val file = indexFile(context)
        val books = if (!file.isFile) emptyMap() else runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val array = root.optJSONArray("books") ?: JSONArray()
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val chaptersArray = o.optJSONArray("chapters") ?: JSONArray()
                val chapters = (0 until chaptersArray.length()).mapNotNull { j ->
                    val c = chaptersArray.optJSONObject(j) ?: return@mapNotNull null
                    LocalBookRules.ChapterRef(c.optString("title"), c.optInt("start"),
                        c.optInt("end"), c.optString("entry"))
                }
                LocalBook(o.optString("id"), o.optString("title"), o.optString("author"),
                    o.optString("format"), o.optString("fileName"), o.optString("coverPath"),
                    o.optLong("addedAt"), chapters)
            }.filter { it.id.isNotBlank() && it.chapters.isNotEmpty() }.associateBy { it.id }
        }.getOrDefault(emptyMap())
        cache = books
        return books
    }

    private fun save(context: Context, books: Map<String, LocalBook>) {
        val array = JSONArray()
        books.values.forEach { book ->
            val chapters = JSONArray()
            book.chapters.forEach { c ->
                chapters.put(JSONObject().put("title", c.title).put("start", c.start)
                    .put("end", c.end).put("entry", c.entry))
            }
            array.put(JSONObject().put("id", book.id).put("title", book.title)
                .put("author", book.author).put("format", book.format)
                .put("fileName", book.fileName).put("coverPath", book.coverPath)
                .put("addedAt", book.addedAt).put("chapters", chapters))
        }
        val file = indexFile(context)
        file.parentFile?.mkdirs()
        val atomic = AtomicFile(file)
        var output: java.io.FileOutputStream? = null
        try {
            output = atomic.startWrite()
            output.write(JSONObject().put("version", 1).put("books", array)
                .toString().toByteArray(Charsets.UTF_8))
            output.flush(); output.fd.sync()
            atomic.finishWrite(output)
        } catch (e: Exception) {
            runCatching { atomic.failWrite(output) }
            throw e
        }
        cache = books
    }

    /** 导入一个 SAF 文件；同内容（哈希相同）去重返回已有书。 */
    suspend fun import(context: Context, uri: Uri): LocalBook = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val displayName = queryName(app, uri)
        val lower = displayName.lowercase()
        val format = when {
            lower.endsWith(".txt") -> "txt"
            lower.endsWith(".epub") -> "epub"
            else -> throw IllegalArgumentException("只支持 TXT / EPUB 本地书：$displayName")
        }
        val limit = if (format == "txt") LocalBookRules.MAX_TXT_BYTES
            else LocalBookRules.MAX_EPUB_BYTES
        val bytes = app.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size().toLong() + count <= limit) { "本地书文件过大" }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        } ?: throw IllegalArgumentException("无法读取所选文件")
        if (bytes.isEmpty()) throw IllegalArgumentException("所选文件为空")
        val id = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }.take(24)
        val existing = synchronized(this) { load(app)[id] }
        if (existing != null) return@withContext existing
        val bookDir = File(dir(app), id).apply { mkdirs() }
        val bookFile = File(bookDir, "book.$format")
        bookFile.writeBytes(bytes)
        try {
            val book = when (format) {
                "txt" -> {
                    val text = LocalBookRules.decodeText(bytes)
                    val chapters = LocalBookRules.txtChapters(text)
                    require(chapters.isNotEmpty()) { "TXT 没有可读内容" }
                    LocalBook(id, displayName.removeSuffix(".txt").removeSuffix(".TXT")
                        .ifBlank { "未命名 TXT" }.take(300), "", format,
                        displayName, "", System.currentTimeMillis(), chapters)
                }
                else -> {
                    val entries = LocalBookRules.unzip(bytes)
                    val epub = LocalBookRules.parseEpub(entries)
                    if (epub.encrypted) throw IllegalArgumentException(
                        "EPUB 含 DRM 加密，无法读取正文")
                    var coverPath = ""
                    val coverBytes = epub.coverEntry.takeIf { it.isNotEmpty() }
                        ?.let { entries[it] }?.takeIf { it.size <= 8 * 1024 * 1024 }
                    if (coverBytes != null) {
                        val ext = epub.coverEntry.substringAfterLast('.', "jpg")
                            .lowercase().takeIf { it in setOf("jpg", "jpeg", "png", "webp") } ?: "jpg"
                        val coverFile = File(bookDir, "cover.$ext")
                        coverFile.writeBytes(coverBytes)
                        coverPath = coverFile.absolutePath
                    }
                    LocalBook(id, epub.title, epub.author, format, displayName,
                        coverPath, System.currentTimeMillis(), epub.chapters)
                }
            }
            synchronized(this) { save(app, load(app) + (id to book)) }
            book
        } catch (e: Exception) {
            bookDir.deleteRecursively()
            throw e
        }
    }

    @Synchronized
    fun delete(context: Context, id: String) {
        val app = context.applicationContext
        val books = load(app)
        if (id !in books) return
        save(app, books - id)
        File(dir(app), id).deleteRecursively()
        if (textCache?.first == id) textCache = null
        if (epubCache?.first == id) epubCache = null
    }

    /** 章节正文（纯文本）。token 形如 local://<id>/<index>。 */
    fun chapterText(context: Context, token: String): String {
        val match = Regex("""local://([0-9a-f]{24})/(\d+)""").matchEntire(token.trim())
            ?: throw IllegalArgumentException("本地章节标识无效")
        val (id, indexText) = match.destructured
        val book = find(context, id)
            ?: throw IllegalStateException("本地书文件已移除，请重新导入")
        val chapter = book.chapters.getOrNull(indexText.toInt())
            ?: throw IllegalArgumentException("本地章节不存在")
        val app = context.applicationContext
        val file = File(File(dir(app), id), "book.${book.format}")
        if (!file.isFile) throw IllegalStateException("本地书文件丢失，请重新导入")
        return when (book.format) {
            "txt" -> {
                val text = textCache?.takeIf { it.first == id }?.second
                    ?: LocalBookRules.decodeText(file.readBytes()).also { textCache = id to it }
                LocalBookRules.txtChapterText(text, chapter)
                    .ifBlank { throw IllegalStateException("本章没有可读正文") }
            }
            else -> {
                val entries = epubCache?.takeIf { it.first == id }?.second
                    ?: LocalBookRules.unzip(file.readBytes()).also { epubCache = id to it }
                val data = entries[chapter.entry]
                    ?: throw IllegalStateException("EPUB 章节文件缺失")
                LocalBookRules.xhtmlToText(data.toString(Charsets.UTF_8))
                    .ifBlank { throw IllegalStateException("本章没有可读正文") }
            }
        }
    }

    /** 入架/详情共用的 Vod：目录编码进 vodPlayFrom/vodPlayUrl。 */
    fun vod(book: LocalBook): Vod = Vod(
        vodId = book.id,
        vodName = book.title,
        vodPic = if (book.coverPath.isNotBlank()) "file://${book.coverPath}" else "",
        vodRemarks = "${book.format.uppercase()} · ${book.chapters.size} 章",
        typeName = "本地书",
        vodContent = if (book.author.isNotBlank()) "作者：${book.author}" else "本地导入",
        vodPlayFrom = "本地",
        vodPlayUrl = book.chapters.mapIndexed { index, chapter ->
            "${chapter.title.replace('$', ' ').replace('#', ' ')}\$local://${book.id}/$index"
        }.joinToString("#"),
        contentType = "text",
        author = book.author,
    )

    fun shelfResult(book: LocalBook): SourceSearchResult = SourceSearchResult(
        vod(book),
        RecommendationSnapshot(SOURCE_PREFIX + book.id, "", "", KIND, null))

    fun isLocalSource(sourceId: String) = sourceId.startsWith(SOURCE_PREFIX)
    fun bookIdOf(sourceId: String) = sourceId.removePrefix(SOURCE_PREFIX)

    private fun queryName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getString(0)?.trim().orEmpty()
                if (name.isNotEmpty()) return name.take(300)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.take(300) ?: "本地书"
    }
}
