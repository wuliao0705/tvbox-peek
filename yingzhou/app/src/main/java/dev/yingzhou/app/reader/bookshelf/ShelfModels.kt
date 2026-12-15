package dev.yingzhou.app.reader.bookshelf

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.RecommendationSnapshot

/** Source identity and the original chapter token are never display-transformed. */
data class ShelfBook(
    val key: String,
    val vod: Vod,
    val origin: RecommendationSnapshot,
    val sourceName: String,
    val group: String = "默认",
    val pinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val lastReadAt: Long = 0,
    val groupIndex: Int = 0,
    val chapterIndex: Int = 0,
    val chapterToken: String = "",
    val chapterName: String = "",
) {
    // Avoid accidentally exposing signed URLs, headers, ext or chapter tokens in diagnostics.
    override fun toString(): String = "ShelfBook(key=$key, pinned=$pinned, hasReading=${lastReadAt > 0})"
}

data class ShelfState(
    val loaded: Boolean = false,
    val books: List<ShelfBook> = emptyList(),
    val groups: List<String> = listOf("默认"),
    val error: String = "",
)

/** Safe to display/log: no source data or underlying exception is attached. */
class ReadingShelfException(message: String) : IllegalStateException(message)
