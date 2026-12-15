package dev.yingzhou.app.ui.home

/** At most two complete rows; the caller supplies a font-aware single-row height. */
internal fun filterViewportHeight(rowCount: Int, rowHeight: Float): Float =
    rowHeight.coerceAtLeast(48f) * rowCount.coerceIn(0, 2)

/** Greedy fit for one line. Input widths include text and horizontal padding. */
internal fun visibleFilterIndices(widths: List<Int>, available: Int, selected: Int, gap: Int): List<Int> {
    if (widths.isEmpty() || available <= 0) return emptyList()
    val chosen = selected.takeIf { it in widths.indices }
    if (chosen != null && widths[chosen] > available) return listOf(chosen)
    val result = arrayListOf<Int>()
    if (chosen != null) result += chosen
    fun occupied() = result.sumOf { widths[it] } + gap * (result.size - 1).coerceAtLeast(0)
    for (index in widths.indices) {
        if (index == chosen) continue
        if (occupied() + (if (result.isEmpty()) 0 else gap) + widths[index] <= available) result += index
    }
    if (result.isEmpty()) result += 0
    return result.sorted()
}
