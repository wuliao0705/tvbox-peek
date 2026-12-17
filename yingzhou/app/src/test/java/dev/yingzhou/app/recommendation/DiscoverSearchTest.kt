package dev.yingzhou.app.recommendation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoverSearchTest {
    @Test fun `douban subject search parses poster rating year and paging`() {
        val (items, hasMore) = DiscoverRepository.parseDoubanSearch(
            """{"subjects":{"total":44,"start":0,"count":1,"items":[{"layout":"subject","target_id":"26266893","target_type":"movie","target":{"id":"26266893","title":"流浪地球","year":"2019","card_subtitle":"中国大陆 / 科幻 冒险 / 郭帆 / 吴京","cover_url":"https://qnmob3-sign.doubanio.com/view/photo/large/public/p2545472803.jpg?sa_cv=x&sa_ct=1&imageView2/0/q/80/w/9999/h/120/format/jpg","rating":{"value":7.9}}}]}}""" )
        val item = items.single()
        assertEquals("douban:26266893", item.key)
        assertEquals("2019", item.year)
        assertEquals("7.9", item.rating); assertEquals(DiscoverKind.MOVIE, item.kind)
        assertTrue(item.poster.contains("h/360"))
        assertTrue(hasMore)
    }

    @Test fun `douban search last page has no more`() {
        val (_, hasMore) = DiscoverRepository.parseDoubanSearch(
            """{"subjects":{"total":1,"start":0,"count":1,"items":[{"target":{"id":"1","title":"片","year":"2020","cover_url":"","rating":{"value":0}}}]}}""" )
        assertFalse(hasMore)
    }

    @Test fun `search merge keeps tmdb identity over douban same title year`() {
        val douban = DiscoverTitle("douban:1", "douban", "1", "流浪地球", year = "2019")
        val tmdb = DiscoverTitle("tmdb:movie:9", "tmdb", "9", "流浪地球",
            year = "2019", tmdbId = 9, mediaType = "movie")
        val other = DiscoverTitle("douban:2", "douban", "2", "流浪地球2", year = "2023")
        val merged = DiscoverRepository.mergeSearchResults(listOf(douban, other), listOf(tmdb))
        assertEquals(2, merged.size)
        assertEquals(9, merged[0].tmdbId) // 原位置保留、身份换成 TMDB
        assertEquals("douban:2", merged[1].key)
        // TMDB 已在前时不被豆瓣覆盖；同 key 去重。
        val merged2 = DiscoverRepository.mergeSearchResults(listOf(douban), listOf(tmdb, tmdb))
        assertEquals(1, merged2.size); assertEquals(9, merged2.single().tmdbId)
    }

    @Test fun `http poster urls upgrade to https`() {
        assertEquals("https://lain.bgm.tv/pic/cover/l/1.jpg",
            DiscoverRepository.httpsImage("http://lain.bgm.tv/pic/cover/l/1.jpg"))
        assertEquals("https://img3.doubanio.com/p.jpg",
            DiscoverRepository.httpsImage("https://img3.doubanio.com/p.jpg"))
        val bangumi = DiscoverRepository.parseBangumi(
            """[{"weekday":{"id":1,"cn":"星期一"},"items":[{"id":9,"name":"A","name_cn":"动画","air_date":"2025-01-06","images":{"large":"http://lain.bgm.tv/pic/cover/l/9.jpg"}}]}]""").single()
        assertTrue(bangumi.poster.startsWith("https://"))
    }

    @Test fun `search merge does not fold movie tv same source or missing year`() {
        val movie = DiscoverTitle("douban:1", "douban", "1", "同名",
            year = "2024", kind = DiscoverKind.MOVIE)
        val tv = DiscoverTitle("tmdb:tv:2", "tmdb", "2", "同名",
            year = "2024", tmdbId = 2, mediaType = "tv")
        assertEquals(2, DiscoverRepository.mergeSearchResults(
            listOf(movie), listOf(tv)).size)
        val sameSource = DiscoverTitle("douban:3", "douban", "3", "同名",
            year = "2024", kind = DiscoverKind.MOVIE)
        assertEquals(2, DiscoverRepository.mergeSearchResults(
            listOf(movie, sameSource), emptyList()).size)
        val noYearA = DiscoverTitle("douban:4", "douban", "4", "无年")
        val noYearB = DiscoverTitle("tmdb:movie:5", "tmdb", "5", "无年",
            tmdbId = 5, mediaType = "movie")
        assertEquals(2, DiscoverRepository.mergeSearchResults(
            listOf(noYearA), listOf(noYearB)).size)
    }
}
