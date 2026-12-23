package dev.yingzhou.app.data

import dev.yingzhou.app.follow.FollowItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupDiffTest {

    @Test fun diffCountsNewAndOverlap() {
        val bundle = DataBackup.Bundle(
            history = listOf(
                LibraryStore.HistoryEntry(sourceId = "s1", vodId = "1"),
                LibraryStore.HistoryEntry(sourceId = "s1", vodId = "2"),
            ),
            favorites = listOf(
                LibraryStore.FavoriteEntry(sourceId = "s1", vodId = "1"),
            ),
            follows = listOf(FollowItem(key = "k1", title = "剧")),
            interfaces = listOf(
                DataBackup.InterfaceRef("a", "https://example.com/a.json"),
                DataBackup.InterfaceRef("b", "https://example.com/b.json"),
            ),
            settings = DataBackup.SettingsSnapshot(),
        )
        val diff = BackupDiff.diff(
            bundle,
            currentHistory = listOf(
                LibraryStore.HistoryEntry(sourceId = "s1", vodId = "1")),
            currentFavorites = emptyList(),
            currentFollowKeys = setOf("k1"),
            currentInterfaceUrls = setOf("https://example.com/a.json"),
        )
        assertEquals(1, diff.historyNew)
        assertEquals(1, diff.historyOverlap)
        assertEquals(1, diff.favoritesNew)
        assertEquals(0, diff.followsNew)
        assertEquals(1, diff.interfacesNew)
        assertTrue(diff.describe().contains("历史新增 1"))
        assertTrue(BackupDiff.manifest().contains("明确排除"))
    }
}
