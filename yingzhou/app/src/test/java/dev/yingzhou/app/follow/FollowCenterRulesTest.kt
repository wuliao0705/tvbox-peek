package dev.yingzhou.app.follow

import dev.yingzhou.app.data.LibraryStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowCenterRulesTest {

    private fun history(
        source: String = "s1", id: String = "1", name: String = "庆余年",
        remarks: String = "更新至12集", episode: String = "第10集",
    ) = LibraryStore.HistoryEntry(
        sourceId = source, vodId = id, vodName = name,
        vodRemarks = remarks, episodeName = episode, updatedAt = 100,
    )

    @Test fun parseRemarksAndEpisode() {
        assertEquals(12, FollowCenterRules.latestFromRemarks("更新至12集"))
        assertEquals(40, FollowCenterRules.latestFromRemarks("全40集"))
        assertEquals(0, FollowCenterRules.latestFromRemarks("热播中"))
        assertTrue(FollowCenterRules.isFinishedRemarks("已完结"))
        assertEquals(10, FollowCenterRules.episodeNumber("第10集"))
        assertEquals(3, FollowCenterRules.episodeNumber("EP03"))
        assertEquals(0, FollowCenterRules.episodeNumber("正片"))
    }

    @Test fun candidatesDedupCrossSourceAndSkipFollowed() {
        val candidates = FollowCenterRules.candidates(
            listOf(history(), history(source = "s2", id = "9")),
            listOf(LibraryStore.FavoriteEntry(
                sourceId = "s1", vodId = "2", vodName = "另一部",
                vodRemarks = "全8集")),
            followedKeys = setOf("s1|2"), now = 1000,
        )
        assertEquals(1, candidates.size)
        assertEquals(12, candidates[0].latestEpisode)
        assertEquals(10, candidates[0].watchedEpisode)
    }

    @Test fun syncOnlyIncreasesAndReportsNew() {
        val item = FollowItem(
            key = "s1|1", title = "庆余年", latestEpisode = 10,
            watchedEpisode = 10, lastNotifiedEpisode = 10, addedAt = 1,
        )
        val result = FollowCenterRules.syncWithHistory(
            listOf(item), listOf(history(remarks = "更新至12集")), now = 2000)
        assertEquals(12, result.items[0].latestEpisode)
        assertEquals(1, result.newlyUpdated.size)
        // 旧快照不把集数打回去
        val back = FollowCenterRules.syncWithHistory(
            result.items, listOf(history(remarks = "更新至5集")), now = 3000)
        assertEquals(12, back.items[0].latestEpisode)
        assertTrue(back.newlyUpdated.isEmpty())
    }

    @Test fun dueAndSummary() {
        val item = FollowItem(key = "k", title = "t", latestEpisode = 5,
            watchedEpisode = 3, lastCheckedAt = 0)
        assertTrue(FollowCenterRules.dueForCheck(item, 1000))
        assertFalse(FollowCenterRules.dueForCheck(
            item.copy(lastCheckedAt = 1000), 1000 + 60_000))
        assertFalse(FollowCenterRules.dueForCheck(item.copy(finished = true), Long.MAX_VALUE / 2))
        val summary = FollowCenterRules.summary(listOf(item))
        assertEquals(1, summary.withNew)
        assertEquals(2, summary.newEpisodes)
    }
}
