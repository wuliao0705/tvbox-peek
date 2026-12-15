package dev.yingzhou.app.reader.bookshelf

import java.security.MessageDigest
import java.util.Locale

enum class ShelfSort { RECENT, ADDED, TITLE }

/** Pure Kotlin/JDK rules. Sorting never changes chapter indices or origin tokens. */
object ReadingShelfRules {
    const val DEFAULT_GROUP = "默认"
    const val MAX_BOOKS = 5000

    /** Length framing avoids delimiter collisions; hashes keep URLs out of UI keys/logs. */
    fun key(sourceId: String, vodId: String): String {
        require(sourceId.isNotBlank() && vodId.isNotBlank()) { "书籍或书源标识为空" }
        val framed = "${sourceId.length}:$sourceId${vodId.length}:$vodId"
        return MessageDigest.getInstance("SHA-256").digest(framed.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun groupName(name: String): String {
        require(name.none { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() }) {
            "分组名称不能含控制符"
        }
        val clean = name.trim()
        require(clean.codePointCount(0, clean.length) in 1..40) { "分组名称须为1至40字" }
        return clean
    }

    fun select(
        books: List<ShelfBook>, query: String = "", group: String? = null,
        sort: ShelfSort = ShelfSort.RECENT, pinnedFirst: Boolean = true,
    ): List<ShelfBook> {
        val keyword = query.trim()
        val filtered = books.filter { book ->
            (group.isNullOrBlank() || book.group == group.trim()) &&
                (keyword.isEmpty() || listOf(book.vod.vodName, book.sourceName, book.vod.typeName,
                    book.vod.vodRemarks, book.chapterName).any { it.contains(keyword, ignoreCase = true) })
        }
        val order = when (sort) {
            ShelfSort.RECENT -> compareByDescending<ShelfBook> { it.lastReadAt }
                .thenByDescending { it.createdAt }
            ShelfSort.ADDED -> compareByDescending<ShelfBook> { it.createdAt }
            ShelfSort.TITLE -> compareBy<ShelfBook> { it.vod.vodName.lowercase(Locale.ROOT) }
        }.thenBy { it.key }
        return filtered.sortedWith(if (pinnedFirst) compareByDescending<ShelfBook> { it.pinned }.then(order) else order)
    }

    fun filterAndSort(
        books: List<ShelfBook>, query: String = "", group: String? = null,
        sort: ShelfSort = ShelfSort.RECENT, pinnedFirst: Boolean = true,
    ): List<ShelfBook> = select(books, query, group, sort, pinnedFirst)
}
