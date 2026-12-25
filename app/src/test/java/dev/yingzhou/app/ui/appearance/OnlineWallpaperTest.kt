package dev.yingzhou.app.ui.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineWallpaperTest {
    @Test fun urlIsSfwAndSearchWins() {
        val anime = WALLPAPER_CATEGORIES.first { it.label == "动漫" }
        val url = wallhavenSearchUrl(anime, "海边", 2)
        assertTrue(url.startsWith("https://wallhaven.cc/api/v1/search?"))
        assertTrue(url.contains("categories=010"))
        assertTrue(url.contains("purity=100"))
        assertTrue(url.contains("page=2"))
        assertTrue(url.contains("atleast=1920x1080"))
        assertTrue(url.contains("q=%E6%B5%B7%E8%BE%B9"))
        // 无搜索词用分类预置词，热门带 topRange
        val hot = wallhavenSearchUrl(WALLPAPER_CATEGORIES[0], "", 1)
        assertTrue(hot.contains("sorting=toplist") && hot.contains("topRange=1M"))
    }

    @Test fun parseSkipsBadEntries() {
        val json = """{"data":[
          {"id":"a","path":"https://w.wallhaven.cc/full/a.jpg","resolution":"1920x1080",
           "thumbs":{"large":"https://th.wallhaven.cc/lg/a.jpg"}},
          {"id":"b","path":"http://insecure/b.jpg","thumbs":{"large":"https://th/b.jpg"}},
          {"id":"c","path":"https://w/c.jpg","thumbs":{}}
        ]}"""
        val items = parseWallhaven(json)
        assertEquals(1, items.size)
        assertEquals("1920x1080", items[0].resolution)
        assertTrue(parseWallhaven("{}").isEmpty())
    }
}
