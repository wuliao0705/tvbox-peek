package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.player.PlaybackItem

/** Pure decisions shared by resume UI and progress-key migration. */
internal object ReadingResumeRules {
    fun hasHistory(lastReadAt: Long, chapterName: String, token: String) =
        lastReadAt > 0L || chapterName.isNotBlank() || token.isNotBlank()

    /** Only an unread book may fall back to the first chapter. Duplicate opaque IDs need a choice. */
    fun locate(kind: String, bookId: String, token: String, group: Int,
               chapters: List<Triple<Int, Int, String>>): Pair<Int, Int>? {
        if (token.isBlank()) return null
        if (kind == "PYTHON" && chapters.count { ReadingChapterIdentity.same(kind, bookId, token, it.third) } != 1)
            return null
        return ReadingChapterIdentity.find(kind, bookId, token, group, chapters)
    }

    data class Migration(val from: String, val to: String)

    /** The selected item must be the unique exact token in the actual refreshed catalog. */
    fun migration(previous: PlaybackItem, current: PlaybackItem): Migration? {
        if (previous.sourceKind != current.sourceKind || previous.sourceId.isBlank() ||
            previous.sourceId != current.sourceId || previous.vodId.isBlank() || previous.vodId != current.vodId ||
            !ReadingChapterIdentity.same(current.sourceKind, current.vodId, previous.episodeToken, current.episodeToken)) return null
        fun occurrences(item: PlaybackItem) = item.groups.sumOf { group ->
            group.episodes.count { ReadingChapterIdentity.same(item.sourceKind, item.vodId, item.episodeToken, it.url) }
        }
        if (previous.groups.isEmpty() || occurrences(previous) != 1 || occurrences(current) != 1) return null
        val selected = current.groups.getOrNull(current.groupIndex)?.episodes?.getOrNull(current.episodeIndex)
        if (selected?.url != current.episodeToken) return null
        val from = when (current.sourceKind) {
            "LEGADO" -> {
                if (ReadingChapterIdentity.stableHash(current) == null) return null
                ReadingChapterIdentity.legacyHash(previous)
            }
            "PYTHON" -> {
                if (previous.groupIndex == current.groupIndex && previous.episodeIndex == current.episodeIndex) return null
                ReadingChapterIdentity.storageHash(previous)
            }
            else -> return null
        }
        val to = ReadingChapterIdentity.storageHash(current)
        return if (from == to) null else Migration(from, to)
    }

    /** 试读不入架：只有已在架的书才把进度写回书架，明确加入才转正（见 TrialReadRules）。 */
    fun shouldRecordShelfProgress(kind: ContentKind, alreadyOnShelf: Boolean): Boolean =
        TrialReadRules.shouldRecordShelfProgress(
            kind, if (alreadyOnShelf) ShelfPresence.ON_SHELF else ShelfPresence.NOT_SHELF)

    /** Only a stale panel (older request generation) is blocked; a refresh in
     *  flight must not swallow taps on chapters that are already displayed. */
    fun canSelect(refreshing: Boolean, renderedRequest: Int, currentRequest: Int) =
        renderedRequest == currentRequest

    /** Each offset namespace migrates independently, including an explicit zero at destination. */
    fun missingKeys(migration: Migration, prefixes: List<String>, contains: (String) -> Boolean): List<Migration> =
        prefixes.map { Migration(it + migration.from, it + migration.to) }
            .filter { !contains(it.to) && contains(it.from) }
}
