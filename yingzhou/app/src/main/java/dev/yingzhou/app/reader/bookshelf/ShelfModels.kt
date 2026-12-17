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
    /** 更新检测基线：已知目录章数（0=未知）与上次检测结论/时间。旧档缺失按 0/false 读。 */
    val knownChapters: Int = 0,
    val hasUpdate: Boolean = false,
    val lastCheckedAt: Long = 0,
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
