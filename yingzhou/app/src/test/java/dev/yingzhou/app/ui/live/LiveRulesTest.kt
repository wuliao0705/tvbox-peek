package dev.yingzhou.app.ui.live

import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRulesTest {

    private fun vod(name: String, url: String = "http://x/$name") =
        Vod(vodId = url, vodName = name)

    @Test fun mergeLines() {
        val channels = listOf(
            vod("CCTV-1", "http://a/1"), vod("湖南卫视"), vod("CCTV 1", "http://b/1"),
        )
        val merged = LiveRules.mergeLines(channels, merge = true)
        assertEquals(2, merged.size)
        assertEquals(2, merged[0].lines)
        assertEquals(listOf("http://a/1", "http://b/1"),
            merged[0].alternatives.map { it.vodId })
        val unmerged = LiveRules.mergeLines(channels, merge = false)
        assertEquals(3, unmerged.size)
        assertTrue(unmerged.all { it.lines == 1 })
    }

    @Test fun naturalNameSort() {
        val rows = listOf("CCTV-10", "CCTV-2", "CCTV-1", "湖南卫视")
            .map { LiveChannelRow(vod(it)) }
        val sorted = LiveRules.sort(rows, LiveSort.NAME, { false }, { false })
        assertEquals(listOf("CCTV-1", "CCTV-2", "CCTV-10", "湖南卫视"),
            sorted.map { it.vod.vodName })
        assertTrue(LiveRules.naturalCompare("a2", "a10") < 0)
        assertEquals(0, LiveRules.naturalCompare("CCTV-1", "cctv-1"))
    }

    @Test fun favoritesAndEpgSortStable() {
        val rows = listOf("甲", "乙", "丙").map { LiveChannelRow(vod(it)) }
        val byFav = LiveRules.sort(rows, LiveSort.FAVORITES,
            isFavorite = { it.vodName == "丙" }, hasProgramme = { false })
        assertEquals(listOf("丙", "甲", "乙"), byFav.map { it.vod.vodName })
        val byEpg = LiveRules.sort(rows, LiveSort.EPG,
            isFavorite = { false }, hasProgramme = { it.vodName == "乙" })
        assertEquals(listOf("乙", "甲", "丙"), byEpg.map { it.vod.vodName })
        assertEquals(rows, LiveRules.sort(rows, LiveSort.SOURCE, { true }, { true }))
    }

    @Test fun onlyProgrammeAndLabels() {
        val rows = listOf("甲", "乙").map { LiveChannelRow(vod(it)) }
        assertEquals(1, LiveRules.onlyWithProgramme(rows, true) {
            it.vodName == "甲"
        }.size)
        assertEquals(2, LiveRules.onlyWithProgramme(rows, false) { false }.size)
        assertEquals("央视 23", LiveRules.groupLabel("央视", 23))
        assertEquals("央视", LiveRules.groupLabel("央视", null))
        assertEquals("5 · 全部源",
            LiveRules.countLabel(5, searching = true, LiveSearchScope.ALL_SOURCES))
        assertEquals("5", LiveRules.countLabel(5, searching = false,
            LiveSearchScope.CURRENT))
    }

    @Test fun nearEndAndHost() {
        assertTrue(LiveRules.nearEnd(55, 60))
        assertFalse(LiveRules.nearEnd(10, 60))
        assertFalse(LiveRules.nearEnd(0, 0))
        assertEquals("example.com:8080",
            LiveRules.hostLabel("https://example.com:8080/live.m3u?token=secret"))
        assertEquals("not a url", LiveRules.hostLabel("not a url"))
        // 解析不出 host 时不摊 token
        assertEquals("example.com/live", LiveRules.hostLabel("example.com/live?token=secret"))
    }

    @Test fun normalizeQualityAndFullwidth() {
        assertEquals(LiveRules.normalizeName("湖南卫视"), LiveRules.normalizeName("湖南卫视HD"))
        assertEquals(LiveRules.normalizeName("湖南卫视"), LiveRules.normalizeName("湖南卫视（高清）"))
        assertEquals(LiveRules.normalizeName("CCTV-1"), LiveRules.normalizeName("ＣＣＴＶ-１"))
        val merged = LiveRules.mergeLines(
            listOf(vod("湖南卫视", "http://a/1"), vod("湖南卫视HD", "http://b/1")), true)
        assertEquals(1, merged.size); assertEquals(2, merged[0].lines)
    }

    @Test fun programmeStateAndWindow() {
        val now = 1_700_000_000_000L
        val hour = 3_600_000L
        // 正在播/未播出与回看能力无关
        assertEquals(LiveRules.ProgrammeState.LIVE,
            LiveRules.programmeState(now - hour, now + hour, now, 0))
        assertEquals(LiveRules.ProgrammeState.FUTURE,
            LiveRules.programmeState(now + hour, now + 2 * hour, now, 7))
        // 已播：窗口内可回看、不支持明示、未确认不冒充不支持
        assertEquals(LiveRules.ProgrammeState.PAST_CATCHUP,
            LiveRules.programmeState(now - 2 * hour, now - hour, now, 3))
        assertEquals(LiveRules.ProgrammeState.PAST_NO_CATCHUP,
            LiveRules.programmeState(now - 2 * hour, now - hour, now, 0))
        assertEquals(LiveRules.ProgrammeState.PAST_UNKNOWN,
            LiveRules.programmeState(now - 2 * hour, now - hour, now, null))
        assertEquals(LiveRules.ProgrammeState.PAST_UNKNOWN,
            LiveRules.programmeState(now - 2 * hour, now - hour, now, -1))
        // 超窗边界与解析器同口径：开始时刻 < now-天数 即过期，恰在边界可回看
        val edge = now - 3L * 86_400_000L
        assertEquals(LiveRules.ProgrammeState.PAST_CATCHUP,
            LiveRules.programmeState(edge, edge + hour, now, 3))
        assertEquals(LiveRules.ProgrammeState.PAST_EXPIRED,
            LiveRules.programmeState(edge - 1, edge + hour, now, 3))
        // 窗口起点：支持回开放宽到天数，不支持/未确认只留近 1 小时
        assertEquals(now - 3L * 86_400_000L, LiveRules.programmeWindowStartMs(now, 3))
        assertEquals(now - hour, LiveRules.programmeWindowStartMs(now, 0))
        assertEquals(now - hour, LiveRules.programmeWindowStartMs(now, null))
        assertEquals(now + 48 * hour, LiveRules.programmeWindowEndMs(now))
    }

    @Test fun matchesQueryAcrossFields() {
        assertTrue(LiveRules.matchesQuery("CCTV-1 综合", "央视", "cctv1", "cctv 1"))
        assertTrue(LiveRules.matchesQuery("湖南卫视", "卫视", "", "卫视"))
        assertTrue(LiveRules.matchesQuery("湖南卫视", "卫视", "hunan", "hunan"))
        assertFalse(LiveRules.matchesQuery("湖南卫视", "卫视", "", "东方"))
    }
}
