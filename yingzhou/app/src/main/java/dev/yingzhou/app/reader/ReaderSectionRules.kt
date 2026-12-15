package dev.yingzhou.app.reader

import dev.yingzhou.app.data.PlayGroup

/** Display positions never replace the source's (group, episode) identity. */
internal object ReaderSectionRules {
    const val SIZE = 50
    fun sections(count: Int) = if (count < 1) 0 else (count - 1) / SIZE + 1
    fun position(index: Int, count: Int, reverse: Boolean): Int {
        if (count <= 0) return 0
        val safe = index.coerceIn(0, count - 1)
        return if (reverse) count - 1 - safe else safe
    }
    fun range(section: Int, count: Int): IntRange {
        if (count <= 0) return IntRange.EMPTY
        val first = section.coerceIn(0, sections(count) - 1) * SIZE
        return first..first + (count - 1 - first).coerceAtMost(SIZE - 1)
    }
    fun jump(section: Int, count: Int, reverse: Boolean): Int {
        val range = range(section, count)
        return position(if (reverse) range.last else range.first, count, reverse)
    }

    data class Hit(val group: Int, val episode: Int)
    fun search(groups: List<PlayGroup>, query: String, checkpoint: () -> Unit): List<Hit> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        val number = term.toIntOrNull()?.minus(1)
        return buildList {
            groups.forEachIndexed { g, group ->
                checkpoint()
                val all = group.name.contains(term, ignoreCase = true)
                group.episodes.forEachIndexed { i, episode ->
                    if (i % 256 == 0) checkpoint()
                    if (all || i == number || episode.name.contains(term, ignoreCase = true)) add(Hit(g, i))
                }
            }
        }
    }
}
