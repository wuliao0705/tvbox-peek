package dev.yingzhou.app.recommendation

import dev.yingzhou.app.ui.detail.youtubeVideoId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 豆瓣防盗链头与预告片内播路由单测（实测依据见 DoubanMedia 注释）。 */
class DoubanMediaTest {

    @Test
    fun `doubanio 图片与预告主机都补 Referer 和浏览器 UA`() {
        listOf(
            "https://img3.doubanio.com/view/photo/m/public/p1.jpg",
            "https://img9.doubanio.com/view/celebrity/m/public/p2.jpg",
            "https://img9.doubanio.com/img/trailer/medium/3.jpg",
            "https://vt3.doubanio.com/20261216/x/view/movie/M/4.mp4",
            "https://qnmob3-sign.doubanio.com/view/photo/large/public/p5.jpg?sa_cv=x",
        ).forEach { url ->
            val headers = DoubanMedia.headersFor(url)
            assertEquals(DoubanMedia.REFERER, headers["Referer"])
            assertEquals(DoubanMedia.USER_AGENT, headers["User-Agent"])
            assertTrue(headers.getValue("User-Agent").contains("Mozilla"))
        }
    }

    @Test
    fun `非豆瓣主机不加头且仿冒后缀不命中`() {
        assertTrue(DoubanMedia.headersFor("https://example.com/poster.jpg").isEmpty())
        assertTrue(DoubanMedia.headersFor("https://img3.doubanio.com.evil.com/x.jpg").isEmpty())
        assertTrue(DoubanMedia.headersFor("not a url").isEmpty())
        assertFalse(DoubanMedia.isDoubanMediaHost("douban.com"))
        assertTrue(DoubanMedia.isDoubanMediaHost("IMG3.DOUBANIO.COM"))
    }

    @Test
    fun `YouTube 预告提取 id 走内嵌其余直链走播放器`() {
        assertEquals("abc123", youtubeVideoId("https://www.youtube.com/watch?v=abc123&t=3"))
        assertEquals("abc123", youtubeVideoId("https://youtu.be/abc123"))
        assertEquals("abc123", youtubeVideoId("https://www.youtube.com/embed/abc123"))
        assertNull(youtubeVideoId("https://vt3.doubanio.com/x/movie.mp4"))
        assertNull(youtubeVideoId("https://youtube.com.evil.com/watch?v=abc123"))
    }
}
