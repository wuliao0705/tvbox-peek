package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicDurationChartsTest {
    @Test fun bangDurationUsesSongDurationNotDurationField() {
        val json = """{"musiclist":[{"id":"1","name":"歌","artist":"手","duration":"1","song_duration":"228"}]}"""
        assertEquals(228, KuwoSearch.parseBang(json).first().durationSec)
    }
    @Test fun saneDurationRejectsFake() {
        assertEquals(0, KuwoSearch.saneDuration(1))
        assertEquals(228, KuwoSearch.saneDuration(228))
    }
    @Test fun multiChartsCoverPlatforms() {
        val platforms = MultiPlatformCharts.CHARTS.map { it.platform }.toSet()
        assertTrue(platforms.containsAll(listOf("QQ音乐", "网易云", "酷狗")))
        assertTrue(MultiPlatformCharts.CHARTS.size >= 11)
    }
    @Test fun qqParseInterval() {
        val json = """{"songlist":[{"data":{"songmid":"m1","songname":"歌","interval":258,"singer":[{"name":"手"}],"albumname":"专","albummid":"a1"}}]}"""
        val song = MultiPlatformCharts.parse("qq:26", json).first()
        assertEquals(258, song.durationSec); assertEquals("tx", song.source)
    }
    @Test fun wyParseMsDuration() {
        val json = """{"result":{"tracks":[{"id":123,"name":"歌","duration":170000,"artists":[{"name":"手"}],"album":{"name":"专","picUrl":"http://x/y.jpg"}}]}}"""
        assertEquals(170, MultiPlatformCharts.parse("wy:3778678", json).first().durationSec)
    }
}
