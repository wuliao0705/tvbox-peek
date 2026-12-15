package dev.yingzhou.app.ui.selection

import dev.yingzhou.app.data.PlayGroup

/** Source identity only. Display order, filtering and range positions never become playback IDs. */
data class SelectionAddress(val group: Int, val episode: Int)

/** Unfiltered directories are O(1) views; only search materializes matching source addresses. */
class SelectionDirectory(val group: Int, val total: Int, val matches: List<SelectionAddress>? = null) {
    val size: Int get() = matches?.size ?: total.coerceAtLeast(0)
    fun addressAt(position: Int, reversed: Boolean): SelectionAddress {
        require(position in 0 until size)
        val original = if (reversed) size - 1 - position else position
        return matches?.get(original) ?: SelectionAddress(group, original)
    }
    fun positionOf(address: SelectionAddress, reversed: Boolean): Int {
        val original = matches?.indexOf(address) ?: if (address.group == group && address.episode in 0 until size) address.episode else -1
        return if (original < 0) -1 else if (reversed) size - 1 - original else original
    }
}

object SelectionRules {
    fun pageSize(widthDp: Float, fontScale: Float, list: Boolean): Int = when {
        list || fontScale >= 1.3f -> 50
        widthDp >= 600f -> 200
        widthDp >= 380f -> 100
        else -> 50
    }
    fun pageCount(total: Int, size: Int): Int = if (total <= 0) 0 else (total - 1) / size.coerceAtLeast(1) + 1
    fun pageOf(position: Int, total: Int, size: Int): Int = if (total <= 0) 0 else position.coerceIn(0, total - 1) / size.coerceAtLeast(1)
    fun range(total: Int, page: Int, size: Int): IntRange {
        if (total <= 0) return IntRange.EMPTY
        val start = page.coerceIn(0, pageCount(total, size) - 1) * size.coerceAtLeast(1)
        return start..minOf(total - 1, start + size.coerceAtLeast(1) - 1)
    }
    fun search(groups: List<PlayGroup>, query: String, checkpoint: () -> Unit = {}): List<SelectionAddress> {
        val term = query.trim()
        if (term.isEmpty()) return emptyList()
        val number = term.toIntOrNull()?.takeIf { it > 0 }?.minus(1)
        return buildList {
            groups.forEachIndexed { g, group ->
                checkpoint()
                val wholeGroup = group.name.contains(term, ignoreCase = true)
                group.episodes.forEachIndexed { e, episode ->
                    if (e % 256 == 0) checkpoint()
                    if (wholeGroup || e == number || episode.name.contains(term, ignoreCase = true)) add(SelectionAddress(g, e))
                }
            }
        }
    }
    /** Metadata is advisory. Never create, drop, deduplicate or renumber source entries to match it. */
    fun declaredCount(remarks: String): Int? = Regex("(?:共|总计|总)\\s*(\\d+)\\s*(?:章|集|话|项)")
        .find(remarks)?.groupValues?.getOrNull(1)?.toIntOrNull()
}
