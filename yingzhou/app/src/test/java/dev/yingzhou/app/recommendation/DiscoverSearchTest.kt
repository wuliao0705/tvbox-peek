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
        assertTrue(item.poster.contains("h/720"))
        assertTrue(hasMore)
    }

    @Test fun `douban search last page has no more`() {
        val (_, hasMore) = DiscoverRepository.parseDoubanSearch(
            """{"subjects":{"total":1,"start":0,"count":1,"items":[{"target":{"id":"1","title":"片","year":"2020","cover_url":"","rating":{"value":0}}}]}}""" )
        assertFalse(hasMore)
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
}
