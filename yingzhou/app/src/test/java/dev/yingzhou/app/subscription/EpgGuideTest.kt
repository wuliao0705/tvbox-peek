package dev.yingzhou.app.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgGuideTest {
    private val xml = """
        <tv>
          <channel id="cctv1"><display-name>CCTV-1 综合</display-name></channel>
          <programme start="20261216080000 +0800" stop="20261216090000 +0800" channel="cctv1">
            <title>新闻 &amp; 直播</title><desc>早间</desc>
          </programme>
          <programme start="20261216090000 +0800" stop="20261216100000 +0800" channel="cctv1">
            <title>电视剧</title>
          </programme>
          <programme start="bad" stop="20261216100000 +0800" channel="cctv1"><title>坏数据</title></programme>
        </tv>
    """.trimIndent()

    @Test fun parseAndAlign() {
        val guide = EpgGuide.parse(xml)
        assertEquals(1, guide.channelCount)
        assertEquals(2, guide.programmeCount)
        assertEquals(2, guide.programmesFor("cctv1", "随便").size)
        assertEquals(2, guide.programmesFor("", "CCTV1综合").size)
        assertEquals(0, guide.programmesFor("", "不存在").size)
    }

    @Test fun nowNext() {
        val guide = EpgGuide.parse(xml)
        val at0830 = EpgGuide.parseXmltvTime("20261216083000 +0800")!!
        val (now, next) = guide.nowNext("cctv1", "", at0830)
        assertEquals("新闻 & 直播", now?.title)
        assertEquals("电视剧", next?.title)
        val at0700 = EpgGuide.parseXmltvTime("20261216070000 +0800")!!
        assertNull(guide.nowNext("cctv1", "", at0700).first)
    }

    @Test fun searchProgrammesAndProgress() {
        val guide = EpgGuide.parse(xml)
        val at0830 = EpgGuide.parseXmltvTime("20261216083000 +0800")!!
        // 正在播的「新闻 & 直播」可按节目名搜到，带频道显示名。
        val hits = guide.searchProgrammes("新闻", at0830)
        assertEquals(1, hits.size)
        assertEquals("CCTV-1 综合", hits[0].first)
        assertEquals("新闻 & 直播", hits[0].second.title)
        // 已结束的节目不返回；空查询不返回。
        val at1030 = EpgGuide.parseXmltvTime("20261216103000 +0800")!!
        assertEquals(0, guide.searchProgrammes("新闻", at1030).size)
        assertEquals(0, guide.searchProgrammes("  ", at0830).size)
        // 08:30 在 08:00-09:00 节目中点。
        assertEquals(0.5f, guide.progressOf(hits[0].second, at0830), 0.001f)
    }

    @Test fun timeZones() {
        val a = EpgGuide.parseXmltvTime("20261216080000 +0800")
        val b = EpgGuide.parseXmltvTime("20261216000000 +0000")
        assertEquals(a, b)
        assertNull(EpgGuide.parseXmltvTime("2026"))
    }
}
