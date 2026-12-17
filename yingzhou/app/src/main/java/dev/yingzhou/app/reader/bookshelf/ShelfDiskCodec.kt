package dev.yingzhou.app.reader.bookshelf

import dev.yingzhou.app.data.Vod
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** All-or-nothing parsing: never skip malformed records, reset groups or silently trim books. */
internal object ShelfDiskCodec {
    const val MAX_BYTES = 64 * 1024 * 1024
    private const val VERSION = 1

    fun encode(state: ShelfState): ByteArray = safe {
        validate(state)
        val root = JSONObject().put("version", VERSION).put("groups", JSONArray(state.groups))
            .put("books", JSONArray().apply { state.books.forEach { put(bookJson(it)) } })
        root.toString().toByteArray(Charsets.UTF_8).also { require(it.size <= MAX_BYTES) }
    }

    fun decode(bytes: ByteArray): ShelfState = safe {
        require(bytes.size <= MAX_BYTES)
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        val parser = JSONTokener(text)
        val root = parser.nextValue() as? JSONObject ?: error("invalid root")
        require(parser.nextClean() == '\u0000')
        require(root.index("version") == VERSION)
        val groups = root.getJSONArray("groups")
        val books = root.getJSONArray("books")
        require(books.length() <= ReadingShelfRules.MAX_BOOKS)
        ShelfState(loaded = true,
            books = (0 until books.length()).map { book(books.getJSONObject(it)) },
            groups = (0 until groups.length()).map { groups.get(it).let { name -> require(name is String); name } })
            .also(::validate)
    }

    private fun validate(state: ShelfState) {
        require(state.books.size <= ReadingShelfRules.MAX_BOOKS)
        require(state.groups.firstOrNull() == ReadingShelfRules.DEFAULT_GROUP)
        require(state.groups.distinct().size == state.groups.size)
        require(state.groups.all { ReadingShelfRules.groupName(it) == it })
        require(state.books.map { it.key }.distinct().size == state.books.size)
        state.books.forEach {
            require(it.key == ReadingShelfRules.key(it.origin.sourceId, it.vod.vodId))
            require(it.group in state.groups)
            require(it.createdAt >= 0 && it.updatedAt >= it.createdAt && it.lastReadAt >= 0)
            require(it.groupIndex >= 0 && it.chapterIndex >= 0)
            require(it.knownChapters >= 0 && it.lastCheckedAt >= 0)
            require(it.lastReadAt <= it.updatedAt)
        }
    }

    private fun bookJson(book: ShelfBook): JSONObject = JSONObject().put("key", book.key)
        .put("vod", vodJson(book.vod)).put("origin", SnapshotCodec.toJson(book.origin))
        .put("sourceName", book.sourceName).put("group", book.group).put("pinned", book.pinned)
        .put("createdAt", book.createdAt).put("updatedAt", book.updatedAt).put("lastReadAt", book.lastReadAt)
        .put("groupIndex", book.groupIndex).put("chapterIndex", book.chapterIndex)
        .put("chapterToken", book.chapterToken).put("chapterName", book.chapterName)
        .put("knownChapters", book.knownChapters).put("hasUpdate", book.hasUpdate)
        .put("lastCheckedAt", book.lastCheckedAt)

    private fun book(o: JSONObject): ShelfBook = ShelfBook(o.text("key"), vod(o.getJSONObject("vod")),
        SnapshotCodec.fromJson(o.getJSONObject("origin")), o.text("sourceName"), o.text("group"), o.flag("pinned"),
        o.stamp("createdAt"), o.stamp("updatedAt"), o.stamp("lastReadAt"), o.index("groupIndex"),
        o.index("chapterIndex"), o.text("chapterToken"), o.text("chapterName"),
        // 更新检测字段为后加：旧档缺失按未知/无更新读，不整档拒读。
        knownChapters = o.optInt("knownChapters").coerceAtLeast(0),
        hasUpdate = o.optBoolean("hasUpdate"),
        lastCheckedAt = o.optLong("lastCheckedAt").coerceAtLeast(0))

    private fun vodJson(vod: Vod): JSONObject = JSONObject().put("vodId", vod.vodId).put("vodName", vod.vodName)
        .put("vodPic", vod.vodPic).put("vodRemarks", vod.vodRemarks).put("vodYear", vod.vodYear)
        .put("vodArea", vod.vodArea).put("typeName", vod.typeName).put("vodContent", vod.vodContent)
        .put("vodPlayFrom", vod.vodPlayFrom).put("vodPlayUrl", vod.vodPlayUrl).put("contentType", vod.contentType)
        .put("author", vod.author).put("latest", vod.latest).put("wordCount", vod.wordCount)
        .put("updateTime", vod.updateTime)
        .put("vodPicHeaders", vod.vodPicHeaders)
    private fun vod(o: JSONObject): Vod = Vod(o.text("vodId"), o.text("vodName"), o.text("vodPic"),
        o.text("vodRemarks"), o.text("vodYear"), o.text("vodArea"), o.text("typeName"), o.text("vodContent"),
        o.text("vodPlayFrom"), o.text("vodPlayUrl"), o.text("contentType"),
        o.optString("author"), o.optString("latest"), o.optString("wordCount"),
        vodPicHeaders = o.optString("vodPicHeaders"), updateTime = o.optString("updateTime"))

    private inline fun <T> safe(block: () -> T): T = try { block() }
        catch (_: Exception) { throw ReadingShelfException("书架数据格式无效，原记录已保留") }
}
