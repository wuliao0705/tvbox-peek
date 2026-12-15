package dev.yingzhou.app.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchWallpaperStyleTest {
    @Test fun standaloneSearchOnlyUsesAnActiveWallpaper() {
        assertTrue(searchUsesWallpaper(wallpaperThrough = true, wallpaperActive = true))
        assertFalse(searchUsesWallpaper(wallpaperThrough = true, wallpaperActive = false))
    }

    @Test fun embeddedSearchKeepsReadingSurfaceEvenWithAppWallpaper() {
        assertFalse(searchUsesWallpaper(wallpaperThrough = false, wallpaperActive = true))
        assertFalse(searchUsesWallpaper(wallpaperThrough = false, wallpaperActive = false))
    }

    @Test fun allThreeSearchLayoutsKeepTheirSavedNamesAndColumns() {
        val expected = mapOf("list" to 1, "cards_2" to 2, "cards_3" to 3)
        SearchResultLayout.entries.forEach { layout ->
            assertEquals(expected[layout.preference], layout.columns)
            assertEquals(layout, SearchResultLayout.fromPreference(layout.preference))
        }
    }
}
