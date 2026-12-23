package io.legado.app.ui.book.source.manage

import io.legado.app.data.entities.BookSourcePart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookSourceMetaLineTest {

    @Test
    fun metaLineJoinsRealFieldsOnly() {
        val source = BookSourcePart(
            bookSourceUrl = "https://www.example.com:8443/path?q=1",
            bookSourceName = "示例源",
            bookSourceGroup = "小说合集",
            respondTime = 5772,
            hasExploreUrl = true,
            enabledExplore = true,
            hasLoginUrl = true
        )
        assertEquals(
            "小说合集 · www.example.com · 5.8s · 发现 · 需登录",
            bookSourceMetaLine(source)
        )
    }

    @Test
    fun unmeasuredRespondTimeIsHidden() {
        val source = BookSourcePart(
            bookSourceUrl = "https://a.b.com",
            bookSourceName = "源",
            respondTime = 180000
        )
        assertEquals("a.b.com", bookSourceMetaLine(source))
    }

    @Test
    fun subSecondRespondTimeUsesMs() {
        val source = BookSourcePart(
            bookSourceUrl = "http://x.y.cn",
            bookSourceName = "源",
            respondTime = 320
        )
        assertEquals("x.y.cn · 320ms", bookSourceMetaLine(source))
    }

    @Test
    fun emptyWhenNoInfo() {
        val source = BookSourcePart(bookSourceUrl = "", bookSourceName = "源")
        assertEquals("", bookSourceMetaLine(source))
    }

    @Test
    fun hostParsing() {
        assertEquals("www.example.com", bookSourceHost("https://user@www.example.com:443/a"))
        assertNull(bookSourceHost("not-a-url"))
        assertNull(bookSourceHost(""))
    }
}
