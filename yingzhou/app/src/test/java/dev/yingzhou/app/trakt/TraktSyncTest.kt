package dev.yingzhou.app.trakt

import org.junit.Assert.*
import org.junit.Test

// 路6 Koreplay 对照吸收：Trakt 同步地基单测（未本地运行，随打包跑全量）。
class TraktSyncTest {
    private val ids = ExternalIds(tmdb = 1399, imdb = "tt0944947")

    @Test fun stableKeyPriority() {
        assertEquals("tmdb:1399", ids.stableKey())
        assertEquals("imdb:tt0944947", ExternalIds(imdb = "TT0944947").stableKey())
        assertEquals("", ExternalIds().stableKey())
        assertFalse(ExternalIds().hasAny)
    }

    @Test fun mergeWatchlistUnionEarliestAdded() {
        val local = TraktSnapshot(watchlist = listOf(
            WatchlistItem(ids, TraktMediaKind.SHOW, "权力的游戏", 2011, addedAtMs = 5000)))
        val remote = TraktSnapshot(watchlist = listOf(
            WatchlistItem(ExternalIds(tmdb = 1399, slug = "game-of-thrones"),
                TraktMediaKind.SHOW, "权力的游戏", 2011, addedAtMs = 3000),
            WatchlistItem(ExternalIds(tmdb = 42), TraktMediaKind.MOVIE, "另一部", 2020, 4000)))
        val merged = TraktSync.merge(local, remote)
        assertEquals(2, merged.watchlist.size)
        val got = merged.watchlist.first { it.ids.tmdb == 1399 }
        assertEquals(3000L, got.addedAtMs)
        assertEquals("tt0944947", got.ids.imdb)
        assertEquals("game-of-thrones", got.ids.slug)
    }

    @Test fun mergeHistoryKeepsRewatchesAndProgressNewestWins() {
        val local = TraktSnapshot(
            history = listOf(HistoryItem(ids, TraktMediaKind.EPISODE, "权游", 1, 1, 1000)),
            progress = listOf(PlaybackProgress(ids, TraktMediaKind.EPISODE, "权游", 1, 2, 40, 2000)),
        )
        val remote = TraktSnapshot(
            history = listOf(
                HistoryItem(ids, TraktMediaKind.EPISODE, "权游", 1, 1, 1000),
                HistoryItem(ids, TraktMediaKind.EPISODE, "权游", 1, 1, 9000),
            ),
            progress = listOf(
                PlaybackProgress(ids, TraktMediaKind.EPISODE, "权游", 1, 2, 80, 3000),
                PlaybackProgress(ids, TraktMediaKind.EPISODE, "权游", 1, 3, 100, 3000),
            ),
        )
        val merged = TraktSync.merge(local, remote)
        assertEquals(2, merged.history.size) // 同集两次观看保留、完全相同去重
        assertEquals(1, merged.progress.size) // 100% 进度不保留
        assertEquals(80, merged.progress.first().percent)
    }

    @Test fun mergeCalendarRemoteWins() {
        val local = TraktSnapshot(calendar = listOf(CalendarEntry(ids, "权游", 2, 1, 1000)))
        val remote = TraktSnapshot(calendar = listOf(CalendarEntry(ids, "权游", 2, 1, 2000)))
        assertEquals(2000L, TraktSync.merge(local, remote).calendar.first().firstAiredMs)
    }

    @Test fun exportImportRoundtrip() {
        val snapshot = TraktSnapshot(
            watchlist = listOf(WatchlistItem(ids, TraktMediaKind.SHOW, "权力的游戏", 2011, 5000)),
            history = listOf(HistoryItem(ids, TraktMediaKind.EPISODE, "权游", 1, 1, 6000)),
            progress = listOf(PlaybackProgress(ids, TraktMediaKind.EPISODE, "权游", 1, 2, 40, 7000)),
            calendar = listOf(CalendarEntry(ids, "权游", 2, 1, 8000)),
            exportedAtMs = 9000,
        )
        val result = TraktSync.importJson(TraktSync.exportJson(snapshot))
        assertTrue(result.errors.toString(), result.ok)
        val back = result.snapshot!!
        assertEquals(1, back.watchlist.size)
        assertEquals("tt0944947", back.watchlist.first().ids.imdb)
        assertEquals(1, back.history.size)
        assertEquals(40, back.progress.first().percent)
        assertEquals(8000L, back.calendar.first().firstAiredMs)
    }

    @Test fun importRejectsWrongFormatAndReportsBadRows() {
        assertFalse(TraktSync.importJson("""{"format":"other","schema":1}""").ok)
        assertFalse(TraktSync.importJson("not json").ok)
        val badRow = """
            {"format":"yz-trakt","schema":1,
             "watchlist":[{"ids":{"tmdb":1},"kind":"show","title":"好剧","addedAt":1},
                          {"ids":{"tmdb":2},"kind":"bogus","title":"坏行"}],
             "progress":[{"ids":{"tmdb":1},"kind":"show","title":"好剧","percent":150}]}
        """.trimIndent()
        val result = TraktSync.importJson(badRow)
        assertNotNull(result.snapshot)
        assertEquals(1, result.snapshot!!.watchlist.size)
        assertEquals(2, result.errors.size)
    }

    @Test fun disabledRemoteNeverFakesSuccess() {
        assertTrue(DisabledTraktRemote.pull() is TraktRemote.Outcome.NotConfigured)
        assertTrue(DisabledTraktRemote.push(TraktSnapshot())
            is TraktRemote.Outcome.NotConfigured)
    }
}
