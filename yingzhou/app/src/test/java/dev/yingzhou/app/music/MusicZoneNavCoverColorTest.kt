package dev.yingzhou.app.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音乐专区自有导航 + 封面候选链补全 + 封面取色 + 歌词偏移同步
 * （纯逻辑，2026-12-17）。无 JDK 本地未跑，须 CI 验证。
 */
class MusicZoneNavCoverColorTest {

    @Test fun bottomBarTabsAreDiscoverChartsLibraryMine() {
        assertEquals(listOf("发现", "榜单", "歌单", "我的"),
            MusicZoneTab.entries.map { it.label })
        assertEquals(listOf("compass", "chart", "list", "user"),
            MusicZoneTab.entries.map { it.icon })
    }

    @Test fun backGoesSubPageThenDiscoverThenExit() {
        // 子页打开时先关子页，与当前页签无关。
        assertEquals(MusicBackAction.CLOSE_SUBPAGE,
            MusicNavRules.backAction(MusicZoneTab.DISCOVER, true))
        assertEquals(MusicBackAction.CLOSE_SUBPAGE,
            MusicNavRules.backAction(MusicZoneTab.MINE, true))
        // 非发现页签退回发现页，发现页再退才退出专区。
        assertEquals(MusicBackAction.GO_DISCOVER,
            MusicNavRules.backAction(MusicZoneTab.CHARTS, false))
        assertEquals(MusicBackAction.GO_DISCOVER,
            MusicNavRules.backAction(MusicZoneTab.LIBRARY, false))
        assertEquals(MusicBackAction.GO_DISCOVER,
            MusicNavRules.backAction(MusicZoneTab.MINE, false))
        assertEquals(MusicBackAction.EXIT_ZONE,
            MusicNavRules.backAction(MusicZoneTab.DISCOVER, false))
    }

    @Test fun candidatesUpgradeHttpBeforeFallingBack() {
        assertEquals(
            listOf("https://img.example/a.jpg", "http://img.example/a.jpg",
                "https://img.example/b.jpg"),
            MusicCover.candidates(listOf(
                "http://img.example/a.jpg", "", "null",
                "https://img.example/b.jpg", "http://img.example/a.jpg")))
    }

    @Test fun songAndCollectionCandidatesFallBackToRawAndSongs() {
        val song = MusicSong(id = "1", title = "歌", cover = "",
            raw = """{"picUrl":"https://img.example/raw.jpg"}""")
        assertEquals(listOf("https://img.example/raw.jpg"),
            MusicCover.songCandidates(song))
        val songs = listOf(
            MusicSong(id = "2", title = "甲",
                cover = "http://img.example/1.jpg"),
            MusicSong(id = "3", title = "乙",
                cover = "https://img.example/2.jpg"),
        )
        // 集合封面为空时落到前几首真歌曲图，http 先试 https。
        assertEquals(
            listOf("https://img.example/1.jpg", "http://img.example/1.jpg",
                "https://img.example/2.jpg"),
            MusicCover.collectionCandidates(null, songs))
        // 集合自带封面优先，歌曲图作兜底。
        assertEquals("https://img.example/sheet.jpg",
            MusicCover.collectionCandidates(
                "https://img.example/sheet.jpg", songs).first())
        assertTrue(MusicCover.collectionCandidates(null, emptyList())
            .isEmpty())
    }

    @Test fun sameUrlIgnoresHttpHttpsSchemeOnly() {
        assertTrue(MusicCover.sameUrl(
            "https://img.example/a.jpg", "http://img.example/a.jpg"))
        assertTrue(MusicCover.sameUrl(
            "//img.example/a.jpg", "https://img.example/a.jpg"))
        assertFalse(MusicCover.sameUrl(
            "https://img.example/a.jpg", "https://img.example/b.jpg"))
        assertFalse(MusicCover.sameUrl("", "https://img.example/a.jpg"))
        assertFalse(MusicCover.sameUrl("null", "null"))
    }

    @Test fun dominantColorPrefersSaturatedOverGrayBackground() {
        val gray = (0xFF shl 24) or (0x88 shl 16) or (0x88 shl 8) or 0x88
        val red = (0xFF shl 24) or (0xD0 shl 16) or (0x20 shl 8) or 0x20
        // 灰底像素更多，但高饱和红应胜出（封面主体色）。
        val pixels = IntArray(60) { gray } + IntArray(40) { red }
        val color = MusicCoverColor.dominant(pixels)
        assertNotNull(color)
        val r = (color!! ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        assertTrue("r=$r g=$g", r > 150 && g < 90)
        assertEquals(0xFF, (color ushr 24) and 0xFF)
    }

    @Test fun dominantColorSkipsTransparentAndEmpty() {
        assertNull(MusicCoverColor.dominant(IntArray(0)))
        assertNull(MusicCoverColor.dominant(
            intArrayOf(0x00FF0000, 0x10FF0000)))
        val blue = (0xFF shl 24) or (0x20 shl 16) or (0x40 shl 8) or 0xE0
        assertEquals(blue, MusicCoverColor.dominant(intArrayOf(blue, blue)))
    }

    @Test fun lyricOffsetShiftsSyncIndexAndClamps() {
        val lines = LrcParser.merge(
            "[00:00.00]第一行\n[00:05.00]第二行",
            "[00:00.00]first\n[00:05.00]second")
        assertEquals("first", lines[0].translation)
        assertEquals("second", lines[1].translation)
        // 无偏移：4.6s 还在第一行；+0.5s 偏移（歌词提前）进第二行；
        // -0.5s 偏移（歌词延后）5.2s 仍停第一行。
        assertEquals(0, LrcParser.indexAt(lines, 4600))
        assertEquals(1, LrcParser.indexAt(lines, 4600 + 500))
        assertEquals(0, LrcParser.indexAt(lines, 5200 - 500))
        assertEquals(LyricSettings.MAX_OFFSET_MS,
            LyricSettings(offsetMs = 99_000).clamped().offsetMs)
        assertEquals(-LyricSettings.MAX_OFFSET_MS,
            LyricSettings(offsetMs = -99_000).clamped().offsetMs)
    }
}
