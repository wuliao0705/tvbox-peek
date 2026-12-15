package dev.yingzhou.app.ui.reader

/** Pure presentation decisions for the bookshelf and source catalog. */
enum class ShelfContentState { CONTENT, LOADING, INITIAL_ERROR, SEARCH_EMPTY, GROUP_EMPTY, EMPTY }

enum class SourceCatalogEmptyState { NO_SOURCES, ALL_DISABLED, HAS_ENABLED }

/** Existing books remain visible before considering loading/errors; empty states are exclusive. */
internal fun shelfContentState(
    loaded: Boolean,
    hasVisibleBooks: Boolean,
    hasAnyBooks: Boolean,
    queryActive: Boolean,
    nonDefaultGroup: Boolean,
    initialError: Boolean,
): ShelfContentState = when {
    hasVisibleBooks -> ShelfContentState.CONTENT
    !loaded -> ShelfContentState.LOADING
    initialError && !hasAnyBooks -> ShelfContentState.INITIAL_ERROR
    queryActive -> ShelfContentState.SEARCH_EMPTY
    nonDefaultGroup -> ShelfContentState.GROUP_EMPTY
    else -> ShelfContentState.EMPTY
}

/** Minimum adaptive grid cell expands with system font scale; width determines actual column count. */
internal fun shelfGridMinCellDp(fontScale: Float): Int = when {
    fontScale >= 1.7f -> 184
    fontScale >= 1.3f -> 144
    else -> 104
}

internal fun shelfGridColumnCount(availableWidthDp: Int, fontScale: Float): Int {
    val cell = shelfGridMinCellDp(fontScale)
    val horizontalPadding = 24 // 12dp on each edge, matching the screen grid
    val gap = 12
    val inner = (availableWidthDp - horizontalPadding).coerceAtLeast(cell)
    return ((inner + gap) / (cell + gap)).coerceAtLeast(1)
}

/** A stacked source row gives names and controls independent width at narrow / large-text sizes. */
internal fun sourceRowUsesStackedControls(availableWidthDp: Int, fontScale: Float): Boolean =
    availableWidthDp < 344 || fontScale >= 1.3f

internal fun sourceCatalogEmptyState(totalSources: Int, enabledSources: Int): SourceCatalogEmptyState = when {
    totalSources <= 0 -> SourceCatalogEmptyState.NO_SOURCES
    enabledSources <= 0 -> SourceCatalogEmptyState.ALL_DISABLED
    else -> SourceCatalogEmptyState.HAS_ENABLED
}
