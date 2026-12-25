package dev.yingzhou.app.ui.home

/** 筛选展开区同时最多露三个二级分类维度行（2026-12-26 哥哥定）。 */
internal const val FILTER_VISIBLE_ROWS = 3

/**
 * At most three complete dimension rows; more dimensions scroll inside the
 * expanded area instead of pushing the page down. The caller supplies a
 * font-aware single-row height.
 */
internal fun filterViewportHeight(rowCount: Int, rowHeight: Float): Float =
    rowHeight.coerceAtLeast(48f) * rowCount.coerceIn(0, FILTER_VISIBLE_ROWS)

/**
 * First item shown when a horizontally scrolling filter row first appears.
 * Start one item before the selection so the selected chip keeps a neighbour
 * as context instead of sitting flush against the dimension label.
 */
internal fun filterRowInitialIndex(selected: Int, optionCount: Int): Int {
    if (optionCount <= 0 || selected <= 0) return 0
    return (selected - 1).coerceAtMost(optionCount - 1)
}

/**
 * Whether the selected chip must be scrolled into the row viewport.
 * Fully inside counts as visible; so does an over-wide chip that already
 * covers the whole viewport (scrolling could not reveal more of it).
 */
internal fun filterItemNeedsScroll(
    itemOffset: Int,
    itemSize: Int,
    viewportStart: Int,
    viewportEnd: Int,
): Boolean {
    if (itemSize <= 0 || viewportEnd <= viewportStart) return true
    val itemEnd = itemOffset + itemSize
    val fullyInside = itemOffset >= viewportStart && itemEnd <= viewportEnd
    val coversViewport = itemOffset <= viewportStart && itemEnd >= viewportEnd
    return !fullyInside && !coversViewport
}

/**
 * Scroll offset when bringing the selected chip into view: leave a slice of
 * the previous chip as context only when chip + context fit the viewport,
 * otherwise align to the start so a wide chip is not clipped further.
 */
internal fun filterRowScrollOffsetPx(itemWidthPx: Int, viewportWidthPx: Int, contextPx: Int): Int =
    if (contextPx > 0 && itemWidthPx + contextPx <= viewportWidthPx) -contextPx else 0
