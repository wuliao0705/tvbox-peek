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

    @Test fun domesticSourcesAndProgress() {
        assertTrue(wallpaper360Url(WALLPAPER_CATEGORIES[3], "", 2).contains("cid=12"))
        assertTrue(wallpaper360Url(WALLPAPER_CATEGORIES[0], "海边", 1).contains("a=search"))
        val items = parseWallpaper360(
            "{\"data\":[{\"id\":\"1\",\"img_1600_900\":\"http://p1.qhimg.com/a.jpg\"," +
            "\"img_1024_768\":\"http://p1.qhimg.com/b.jpg\"}]}")
        assertEquals("https://p1.qhimg.com/a.jpg", items[0].full)
        val bing = parseBingWallpaper(
            "{\"images\":[{\"startdate\":\"20261226\",\"urlbase\":\"/th?id=OHR.X\"}]}")
        assertTrue(bing[0].full.startsWith("https://cn.bing.com/"))
        assertEquals(2, wallpaperDownloadUrls("https://w/a.jpg").size)
        assertTrue(wallpaperProgressLabel(1048576, 2097152).contains("50%"))
        assertTrue(wallpaperProgressLabel(1048576, -1).contains("1.0 MB"))
    }

    @Test fun domesticCategoriesAreDistinct() {
        // 风景/城市/星空同 cid=9：国内源必须走中文词搜索，否则三分类同列表。
        val landscape = WALLPAPER_CATEGORIES.first { it.label == "风景" }
        val city = WALLPAPER_CATEGORIES.first { it.label == "城市" }
        assertTrue(wallpaper360Url(landscape, "", 1).contains("a=search"))
        assertTrue(wallpaper360Url(city, "", 2).contains("a=search"))
        assertTrue(wallpaper360Url(landscape, "", 1) != wallpaper360Url(city, "", 1))
        // 用户搜索词优先于分类词；无分类词的走 cid 列表。
        assertTrue(wallpaper360Url(landscape, "海边", 1)
            .contains("%E6%B5%B7%E8%BE%B9"))
        val anime = WALLPAPER_CATEGORIES.first { it.label == "动漫" }
        assertTrue(wallpaper360Url(anime, "", 1).contains("getAppsByCategory"))
    }

    @Test fun bingPagingStaysInRange() {
        assertTrue(bingWallpaperUrl(1).contains("idx=0"))
        assertTrue(bingWallpaperUrl(2).contains("idx=1"))
        assertTrue(bingWallpaperUrl(99).contains("idx=7"))
    }

    @Test fun mergeDedupesById() {
        fun item(id: String) = OnlineWallpaperItem(id, "https://t/$id", "https://f/$id", "")
        val page1 = listOf(item("a"), item("b"))
        // 随机/兜底重叠：重复 id 进 LazyGrid key 会崩，合并必须去重。
        assertEquals(listOf("a", "b", "c"),
            mergeWallpaperItems(page1, listOf(item("b"), item("c")), append = true)
                .map { it.id })
        assertEquals(listOf("x"),
            mergeWallpaperItems(page1, listOf(item("x"), item("x")), append = false)
                .map { it.id })
    }
}
