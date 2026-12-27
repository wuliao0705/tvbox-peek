package dev.yingzhou.app.reader

/**
 * 有声书续听定位纯逻辑。
 * 思路参考 wanderwildwood/mimidoku（GPL-3.0，本地/Audiobookshelf/Nextcloud 每本记位置），
 * 只借鉴概念，不复制代码。只判定书签指向哪段音频，不执行播放、不改书签。
 */
object AudiobookResumeResolver {
    enum class Kind { RESUME, NEXT, FINISHED, NEEDS_CONFIRM }
    data class Bookmark(val bookId: String, val trackId: String,
                        val mediaVersion: String = "", val offsetMs: Long = 0L,
                        val chapterCompleted: Boolean = false)
    data class Track(val id: String, val mediaVersion: String = "",
                     val durationMs: Long? = null, val available: Boolean = true)
    data class Outcome(val kind: Kind, val trackId: String? = null,
                       val offsetMs: Long = 0L, val reason: String = "")

    /** 规则：稳定 ID 定位（章节重排不串章）；重命名只认已确认映射；
     *  版本变了无时间映射不猜偏移；偏移越界不自动跨章；
     *  只有明确完成才续下一可用章；目录不完整时末章不判全书完成。 */
    fun resolve(bookmark: Bookmark, tracks: List<Track>, catalogComplete: Boolean,
                confirmedIdMap: Map<String, String> = emptyMap()): Outcome {
        if (bookmark.bookId.isBlank() || bookmark.trackId.isBlank())
            return Outcome(Kind.NEEDS_CONFIRM, reason = "invalid_bookmark")
        val targetId = confirmedIdMap[bookmark.trackId] ?: bookmark.trackId
        val index = tracks.indexOfFirst { it.id == targetId }
        if (index < 0) return Outcome(Kind.NEEDS_CONFIRM, reason = "track_missing")
        val track = tracks[index]
        if (!bookmark.chapterCompleted) {
            if (!track.available)
                return Outcome(Kind.NEEDS_CONFIRM, track.id, reason = "track_unavailable")
            if (bookmark.mediaVersion.isNotEmpty() && track.mediaVersion.isNotEmpty() &&
                bookmark.mediaVersion != track.mediaVersion && bookmark.offsetMs > 0L)
                return Outcome(Kind.NEEDS_CONFIRM, track.id, reason = "version_changed")
            val dur = track.durationMs
            if (bookmark.offsetMs < 0L || (dur != null && bookmark.offsetMs > dur))
                return Outcome(Kind.NEEDS_CONFIRM, track.id, reason = "offset_out_of_range")
            return Outcome(Kind.RESUME, track.id, bookmark.offsetMs)
        }
        val rest = tracks.drop(index + 1)
        val next = rest.firstOrNull { it.available }
        if (next != null) return Outcome(Kind.NEXT, next.id, 0L)
        if (rest.isNotEmpty())
            return Outcome(Kind.NEEDS_CONFIRM, reason = "next_unavailable")
        return if (catalogComplete) Outcome(Kind.FINISHED)
               else Outcome(Kind.NEEDS_CONFIRM, reason = "catalog_incomplete")
    }
}
