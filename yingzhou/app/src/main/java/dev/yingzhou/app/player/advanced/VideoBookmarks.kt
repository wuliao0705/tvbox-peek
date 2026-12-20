package dev.yingzhou.app.player.advanced

// 作者：无聊
// 学习 MisaTV 1.7「找回一个镜头」：视频书签。按剧保存集号+时间点，
// 点书签跳回该集该秒（跨集先切集再定位）。纯规则层，无 Android 依赖；
// 存储见 PlaybackBehaviorPreferences.bookmarks，接线见 VideoPlayerPage。

data class VideoBookmark(
    val episodeIndex: Int,
    val episodeName: String,
    val positionMs: Long,
    val createdAtMs: Long,
) {
    fun normalized(): VideoBookmark = copy(
        episodeIndex = episodeIndex.coerceAtLeast(0),
        episodeName = episodeName.replace(Regex("[\\p{Cntrl}|;]"), " ").trim().take(60),
        positionMs = positionMs.coerceAtLeast(0L),
        createdAtMs = createdAtMs.coerceAtLeast(0L),
    )
}

object VideoBookmarks {
    const val MAX_PER_SHOW = 200
    /** 同集 2 秒内重复添加视为同一个镜头，更新不新增。 */
    const val DEDUPE_WINDOW_MS = 2_000L

    fun add(existing: List<VideoBookmark>, bookmark: VideoBookmark): List<VideoBookmark> {
        val safe = bookmark.normalized()
        val kept = existing.map { it.normalized() }.filterNot {
            it.episodeIndex == safe.episodeIndex &&
                kotlin.math.abs(it.positionMs - safe.positionMs) <= DEDUPE_WINDOW_MS
        }
        return (kept + safe)
            .sortedWith(compareBy({ it.episodeIndex }, { it.positionMs }))
            .takeLast(MAX_PER_SHOW)
    }

    fun remove(existing: List<VideoBookmark>, target: VideoBookmark): List<VideoBookmark> {
        val safe = target.normalized()
        return existing.map { it.normalized() }.filterNot {
            it.episodeIndex == safe.episodeIndex && it.positionMs == safe.positionMs &&
                it.createdAtMs == safe.createdAtMs
        }
    }

    /** 单行序列化：集号|秒|创建时间|集名，多条以 ; 连接。 */
    fun encode(bookmarks: List<VideoBookmark>): String =
        bookmarks.map { it.normalized() }.joinToString(";") {
            "${it.episodeIndex}|${it.positionMs}|${it.createdAtMs}|${it.episodeName}"
        }

    /** 损坏条目跳过不抛错。 */
    fun decode(raw: String?): List<VideoBookmark> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        return text.split(';').mapNotNull { entry ->
            val p = entry.split('|', limit = 4)
            if (p.size < 3) return@mapNotNull null
            val episode = p[0].toIntOrNull() ?: return@mapNotNull null
            val position = p[1].toLongOrNull() ?: return@mapNotNull null
            val created = p[2].toLongOrNull() ?: 0L
            VideoBookmark(episode, p.getOrElse(3) { "" }, position, created).normalized()
        }.sortedWith(compareBy({ it.episodeIndex }, { it.positionMs })).takeLast(MAX_PER_SHOW)
    }

    fun timeLabel(positionMs: Long): String {
        val total = (positionMs.coerceAtLeast(0L) / 1000L)
        val h = total / 3600; val m = (total % 3600) / 60; val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }
}
