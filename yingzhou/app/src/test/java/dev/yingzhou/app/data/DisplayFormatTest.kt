package dev.yingzhou.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** 小细节一致性：统一展示格式化。 */
class DisplayFormatTest {
    @Test fun bytes() {
        assertEquals("0 B", DisplayFormat.bytes(-5))
        assertEquals("512 B", DisplayFormat.bytes(512))
        assertEquals("1.5 KB", DisplayFormat.bytes(1536))
        assertEquals("2.0 MB", DisplayFormat.bytes(2L * 1024 * 1024))
        assertEquals("1.50 TB", DisplayFormat.bytes(1536L * 1024 * 1024 * 1024))
        assertEquals("1.5 KB/s", DisplayFormat.rate(1536))
    }

    @Test fun clockAndCount() {
        assertEquals("0:00", DisplayFormat.clock(-1000))
        assertEquals("1:05", DisplayFormat.clock(65_000))
        assertEquals("1:01:05", DisplayFormat.clock(3_665_000))
        assertEquals("999", DisplayFormat.count(999))
        assertEquals("1.2万", DisplayFormat.count(12_345))
        assertEquals("1万", DisplayFormat.count(10_000))
        assertEquals("8.6", DisplayFormat.rating(8.64))
        assertEquals("", DisplayFormat.rating(0.0))
        assertEquals("", DisplayFormat.rating(Double.NaN))
    }

    @Test fun playUrlGroupsStayAligned() {
        // 中间空组不能让线路名错位；裸地址里的 $ 不是集名分隔符。
        val groups = PlayUrlParser.parse(
            "线路A\$\$\$线路B\$\$\$线路C",
            "第1集\$https://a/1.m3u8\$\$\$\$\$\$第1集\$https://c/1.m3u8",
        )
        assertEquals(listOf("线路A", "线路C"), groups.map { it.name })
        val bare = PlayUrlParser.parse("", "https://a/v.m3u8?sign=x\$y")
        assertEquals("https://a/v.m3u8?sign=x\$y", bare.first().episodes.first().url)
    }

    @Test fun mediaBadgesNoFalseIso() {
        assertEquals(emptyList<String>(), MediaBadges.of("Episode 12"))
        assertEquals(listOf("原盘"), MediaBadges.of("Movie ISO 原盘"))
        assertEquals(emptyList<String>(), MediaBadges.of("4K", limit = -1))
    }
}
