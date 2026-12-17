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

    /** 一本书的标签：分类与 vodClass 拆段去重；不拿作者/书名冒充标签。 */
    fun bookTags(book: ShelfBook): List<String> =
        listOf(book.vod.typeName, book.vod.vodClass)
            .flatMap { it.split('·', '/', '／', '|', '，', ',', '、', ';', '；') }
            .map { it.trim() }.filter { it.isNotEmpty() && it.length <= 24 }
            // 与筛选的 ignoreCase 口径一致：Fantasy/fantasy 只留一个标签。
            .distinctBy { it.lowercase(Locale.ROOT) }

    /** 书架现有标签及册数（数量降序、名称升序）；无标签的书不产生空标签。 */
    fun shelfTags(books: List<ShelfBook>): List<Pair<String, Int>> {
        val counts = linkedMapOf<String, Pair<String, Int>>()
        for (book in books) for (tag in bookTags(book)) {
            val k = tag.lowercase(Locale.ROOT)
            counts[k] = (counts[k]?.first ?: tag) to ((counts[k]?.second ?: 0) + 1)
        }
        return counts.values
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
    }

    fun select(
        books: List<ShelfBook>, query: String = "", group: String? = null,
        sort: ShelfSort = ShelfSort.RECENT, pinnedFirst: Boolean = true, tag: String? = null,
    ): List<ShelfBook> {
        val keyword = query.trim()
        val wantedTag = tag?.trim().orEmpty()
        val filtered = books.filter { book ->
            (group.isNullOrBlank() || book.group == group.trim()) &&
                (wantedTag.isEmpty() || bookTags(book).any { it.equals(wantedTag, ignoreCase = true) }) &&
                (keyword.isEmpty() || (listOf(book.vod.vodName, book.vod.author, book.sourceName,
                    book.vod.typeName, book.vod.vodClass, book.vod.vodRemarks, book.chapterName,
                    book.group) + bookTags(book)).any { it.contains(keyword, ignoreCase = true) })
        }
        val order = when (sort) {
            ShelfSort.RECENT -> compareByDescending<ShelfBook> { it.lastReadAt }
                .thenByDescending { it.updatedAt }.thenByDescending { it.createdAt }
            ShelfSort.ADDED -> compareByDescending<ShelfBook> { it.createdAt }
            ShelfSort.TITLE -> compareBy<ShelfBook> { it.vod.vodName.lowercase(Locale.ROOT) }
        }.thenBy { it.key }
        return filtered.sortedWith(if (pinnedFirst) compareByDescending<ShelfBook> { it.pinned }.then(order) else order)
    }

    fun filterAndSort(
        books: List<ShelfBook>, query: String = "", group: String? = null,
        sort: ShelfSort = ShelfSort.RECENT, pinnedFirst: Boolean = true, tag: String? = null,
    ): List<ShelfBook> = select(books, query, group, sort, pinnedFirst, tag)
}
