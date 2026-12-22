package dev.yingzhou.app.ui.live

import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    private fun memory(site: String, name: String, url: String = "http://x/$name") =
        LiveChannelMemory(site, url, name)

    @Test fun rotateMemoryAndReturn() {
        val a = memory("s1", "湖南卫视")
        val b = memory("s1", "CCTV-1")
        // 首播：只有上次，无上一个
        val (last1, prev1) = LiveRules.rotateMemory(null, null, a)
        assertEquals(a, last1); assertNull(prev1)
        assertFalse(LiveRules.canReturn(last1, prev1))
        // 换频道：旧上次退为上一个，可切回
        val (last2, prev2) = LiveRules.rotateMemory(last1, prev1, b)
        assertEquals(b, last2); assertEquals(a, prev2)
        assertTrue(LiveRules.canReturn(last2, prev2))
        // 切回上一个：两者互换，可再切回去
        val (last3, prev3) = LiveRules.rotateMemory(last2, prev2, a)
        assertEquals(a, last3); assertEquals(b, prev3)
        // 同频道换线路（含 HD 后缀同频道）：只更新上次，上一个不动
        val bLine2 = memory("s1", "CCTV-1HD", "http://y/1")
        val (last4, prev4) = LiveRules.rotateMemory(last2, prev2, bLine2)
        assertEquals(bLine2, last4); assertEquals(a, prev4)
        // 跨源同名是不同频道，正常轮转
        val aOther = memory("s2", "湖南卫视")
        val (last5, prev5) = LiveRules.rotateMemory(last1, prev1, aOther)
        assertEquals(aOther, last5); assertEquals(a, prev5)
        assertEquals(LiveRules.channelKey("s1", "湖南卫视"),
            LiveRules.channelKey("s1", "湖南卫视（高清）"))
    }

    @Test fun preferredLineFallsBack() {
        val row = LiveRules.mergeLines(listOf(
            vod("湖南卫视", "http://a/1"), vod("湖南卫视HD", "http://b/1"),
            vod("湖南卫视", "http://c/1")), merge = true).single()
        // 记住的线路优先，alternatives 顺序不变（弹窗编号稳定）
        assertEquals("http://c/1", LiveRules.preferredLine(row, "http://c/1").vodId)
        assertEquals(listOf("http://a/1", "http://b/1", "http://c/1"),
            row.alternatives.map { it.vodId })
        // 未记过/记住的已失效：回退代表行首条，不硬播失效地址
        assertEquals("http://a/1", LiveRules.preferredLine(row, "").vodId)
        assertEquals("http://a/1",
            LiveRules.preferredLine(row, "http://gone/1").vodId)
        // 无记忆时播用户实际点的那条；点的那条也已失效才回退代表行
        assertEquals("http://b/1",
            LiveRules.preferredLine(row, "", "http://b/1").vodId)
        assertEquals("http://a/1",
            LiveRules.preferredLine(row, "", "http://gone/2").vodId)
    }

    @Test fun memoryCodecAndLinePrune() {
        val m = LiveChannelMemory("s1", "http://x/1?a=b", "湖南卫视",
            "http://img/1.png", "卫视")
        assertEquals(m, LiveRules.decodeMemory(LiveRules.encodeMemory(m)))
        // 坏数据当无记忆：空/字段数不对/必填为空
        assertNull(LiveRules.decodeMemory(null))
        assertNull(LiveRules.decodeMemory(""))
        assertNull(LiveRules.decodeMemory("only-one-field"))
        assertNull(LiveRules.decodeMemory(
            LiveRules.encodeMemory(m.copy(vodId = ""))))
        // 线路条目编解码与旧格式（无时间戳）兼容
        assertEquals(123L to "http://x/1",
            LiveRules.decodeLineEntry(LiveRules.encodeLineEntry(123L, "http://x/1")))
        assertEquals(0L to "http://x/1", LiveRules.decodeLineEntry("http://x/1"))
        assertEquals(0L to "", LiveRules.decodeLineEntry(null))
        // 修剪：超限删最旧，恰在上限不删
        val entries = mapOf("a" to 1L, "b" to 2L, "c" to 3L)
        assertEquals(listOf("a"), LiveRules.lineKeysToPrune(entries, cap = 2))
        assertTrue(LiveRules.lineKeysToPrune(entries, cap = 3).isEmpty())
    }

    @Test fun matchesQueryAcrossFields() {
        assertTrue(LiveRules.matchesQuery("CCTV-1 综合", "央视", "cctv1", "cctv 1"))
        assertTrue(LiveRules.matchesQuery("湖南卫视", "卫视", "", "卫视"))
        assertTrue(LiveRules.matchesQuery("湖南卫视", "卫视", "hunan", "hunan"))
        assertFalse(LiveRules.matchesQuery("湖南卫视", "卫视", "", "东方"))
    }

    @Test fun qualityLabelOnlyFromWrittenTokens() {
        assertEquals("4K", LiveRules.qualityLabel("CCTV-4K"))
        assertEquals("4K", LiveRules.qualityLabel("湖南卫视", "UHD"))
        assertEquals("1080p", LiveRules.qualityLabel("东方卫视1080p"))
        assertEquals("1080p", LiveRules.qualityLabel("浙江卫视", "全高清"))
        assertEquals("720p", LiveRules.qualityLabel("江苏卫视 720P"))
        assertEquals("HD", LiveRules.qualityLabel("湖南卫视HD"))
        assertEquals("高清", LiveRules.qualityLabel("湖南卫视（高清）"))
        assertEquals("标清", LiveRules.qualityLabel("地方台", "标清"))
        // 没明写不猜；英文名里的字母组合不误标
        assertNull(LiveRules.qualityLabel("湖南卫视"))
        assertNull(LiveRules.qualityLabel("SHDTV Channel"))
        assertNull(LiveRules.qualityLabel("CCTV-1 综合"))
    }

    @Test fun memoryChannelMatchesAcrossLines() {
        val memory = LiveChannelMemory("site1", "http://a/1", "湖南卫视HD")
        assertTrue(LiveRules.isMemoryChannel(memory, "site1", "湖南卫视"))
        assertFalse(LiveRules.isMemoryChannel(memory, "site2", "湖南卫视"))
        assertFalse(LiveRules.isMemoryChannel(memory, "site1", "东方卫视"))
        assertFalse(LiveRules.isMemoryChannel(null, "site1", "湖南卫视"))
        assertFalse(LiveRules.isMemoryChannel(memory, null, "湖南卫视"))
    }
}
