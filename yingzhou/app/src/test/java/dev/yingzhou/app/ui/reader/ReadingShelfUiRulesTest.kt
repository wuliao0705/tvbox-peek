package dev.yingzhou.app.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingShelfUiRulesTest {
    @Test fun shelfStateIsExclusiveAndPreservesContent() {
        assertEquals(ShelfContentState.CONTENT, shelfContentState(false, true, true, false, false, true))
        assertEquals(ShelfContentState.LOADING, shelfContentState(false, false, false, false, false, false))
        assertEquals(ShelfContentState.INITIAL_ERROR, shelfContentState(true, false, false, false, false, true))
        assertEquals(ShelfContentState.SEARCH_EMPTY, shelfContentState(true, false, true, true, false, false))
        assertEquals(ShelfContentState.GROUP_EMPTY, shelfContentState(true, false, true, false, true, false))
        assertEquals(ShelfContentState.EMPTY, shelfContentState(true, false, false, false, false, false))
    }

    @Test fun shelfGridAdaptsToWidthAndFontScale() {
        assertEquals(3, shelfGridColumnCount(360, 1f))
        assertEquals(2, shelfGridColumnCount(320, 1f))
        assertEquals(2, shelfGridColumnCount(360, 1.3f))
        assertEquals(1, shelfGridColumnCount(320, 2f))
    }

    @Test fun sourceRowsStackAtNarrowWidthOrLargeText() {
        assertEquals(true, sourceRowUsesStackedControls(332, 1f))
        assertEquals(true, sourceRowUsesStackedControls(420, 1.3f))
        assertEquals(false, sourceRowUsesStackedControls(420, 1f))
    }

    @Test fun sourceEmptyDistinguishesMissingFromDisabled() {
        assertEquals(SourceCatalogEmptyState.NO_SOURCES, sourceCatalogEmptyState(0, 0))
        assertEquals(SourceCatalogEmptyState.ALL_DISABLED, sourceCatalogEmptyState(3, 0))
        assertEquals(SourceCatalogEmptyState.HAS_ENABLED, sourceCatalogEmptyState(3, 2))
    }
}
