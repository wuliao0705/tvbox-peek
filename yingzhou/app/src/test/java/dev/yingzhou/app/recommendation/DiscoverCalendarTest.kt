package dev.yingzhou.app.recommendation

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DiscoverCalendarTest {
    private fun instant(year: Int, month: Int, day: Int): Long = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai")).apply {
        clear(); set(year, month - 1, day, 12, 0, 0)
    }.timeInMillis
    private fun shelf() = DiscoverShelf("calendar", "日历", "bangumi", (1..7).map { day ->
        DiscoverTitle("bangumi:$day", "bangumi", "$day", "动画$day", calendarDay = day)
    })

    @Test fun sevenDatesStartAtTodayAndRollAcrossYearBoundary() {
        // 2026-12-31 is Thursday; Monday is the fifth returned shelf, not today.
        val rows = DiscoverRepository.calendarShelves(shelf(), instant(2026, 12, 31))
        assertEquals(listOf(4, 5, 6, 7, 1, 2, 3), rows.map { it.calendarDay })
        assertTrue(rows[0].title.contains("12月31日"))
        assertTrue(rows[0].title.endsWith("星期四"))
        assertTrue(rows[1].title.contains("1月1日"))
        assertEquals(7, rows.map { it.key }.toSet().size)
        rows.forEach { row -> assertTrue(row.items.all { it.calendarDay == row.calendarDay }) }
    }

    @Test fun sundayIsNotTruncatedAfterSixtyTotalCalendarTitles() {
        val raw = (1..7).joinToString(prefix = "[", postfix = "]") { day ->
            val items = (1..12).joinToString { n -> """{"id":${day * 100 + n},"name_cn":"动画$day-$n","air_date":"2026-12-01"}""" }
            """{"weekday":{"id":$day},"items":[$items]}"""
        }
        val items = DiscoverRepository.parseBangumi(raw)
        assertEquals(84, items.size)
        val rows = DiscoverRepository.calendarShelves(shelf().copy(items = items), instant(2026, 12, 14))
        assertEquals(listOf(12, 12, 12, 12, 12, 12, 12), rows.map { it.items.size })
    }

    @Test fun emptyAndFailedCalendarStillProvidesEveryDayAndItsError() {
        val rows = DiscoverRepository.calendarShelves(shelf().copy(items = emptyList(), error = "连接超时"), instant(2026, 12, 14))
        assertEquals(7, rows.size)
        assertTrue(rows.all { it.items.isEmpty() && it.error == "连接超时" })
    }

    @Test fun enrichmentKeepsOriginalCatalogueIdentityAndAcquiresTmdbSeasonIdentity() {
        val repo = DiscoverRepository(java.nio.file.Files.createTempDirectory("enrich").toFile(), DiscoverConfig(), DiscoverRepository.publicClient())
        val title = DiscoverTitle("douban:999", "douban", "999", "示例剧", year = "2026", kind = DiscoverKind.TV)
        val match = DiscoverTitle("tmdb:tv:44", "tmdb", "44", "示例剧", year = "2026", kind = DiscoverKind.TV, tmdbId = 44, mediaType = "tv")
        val data = com.google.gson.JsonParser.parseString("""{"id":44,"name":"示例剧","first_air_date":"2026-01-01","seasons":[{"season_number":1,"name":"第一季","episode_count":8}]}""").asJsonObject
        val result = repo.parseTmdbDetail(data, title, match)
        assertEquals(title.key, result.title.key); assertEquals("douban", result.title.provider)
        assertEquals("999", result.title.providerId); assertEquals(44, result.title.tmdbId)
        assertEquals("tv", result.title.mediaType); assertEquals(8, result.seasons.single().episodes)
    }
}
