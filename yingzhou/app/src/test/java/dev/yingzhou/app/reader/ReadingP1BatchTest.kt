package dev.yingzhou.app.reader

import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.bookshelf.ShelfUpdateRules
import dev.yingzhou.app.reader.legado.SourceCapability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A组 P1：发现快照/搜索续页/书架更新/分页一致性/封面负缓存/评论契约。 */
class ReadingP1BatchTest {

    @Test fun hasNextUsesRequestedPageNotEchoed() {
        // 源恒回显 page=1、共 3 页：请求第 2 页仍有下一页，第 3 页没有。
        val page = PageData(list = listOf(Vod(vodId = "a")), page = 1, pageCount = 3)
        assertTrue(page.hasNext(1))
        assertTrue(page.hasNext(2))
        assertFalse(page.hasNext(3))
        // limit 口径与空列表口径不变。
        assertTrue(PageData(list = listOf(Vod(vodId = "a")), limit = 1).hasNext(9))
        assertFalse(PageData(list = emptyList(), limit = 20).hasNext(1))
        assertFalse(PageData(list = emptyList()).hasNext(1))
        assertTrue(PageData(list = listOf(Vod(vodId = "a"))).hasNext(5))
    }

    @Test fun coverNegativeCacheBacksOffAndClearsOnSuccess() {
        var now = 1_000_000L
        val cache = CoverNegativeCache(clock = { now })
        assertFalse(cache.isSuppressed("https://x/a.jpg"))
        cache.recordFailure("https://x/a.jpg")
        assertTrue(cache.isSuppressed("https://x/a.jpg"))
        now += 59_000
        assertTrue(cache.isSuppressed("https://x/a.jpg"))
        now += 2_000
        assertFalse(cache.isSuppressed("https://x/a.jpg"))
        // 再失败退避翻倍（120s）。
        cache.recordFailure("https://x/a.jpg")
        now += 61_000
        assertTrue(cache.isSuppressed("https://x/a.jpg"))
        now += 60_000
        assertFalse(cache.isSuppressed("https://x/a.jpg"))
        // 成功清计数：下次失败重新从 60s 起。
        cache.recordSuccess("https://x/a.jpg")
        cache.recordFailure("https://x/a.jpg")
        now += 61_000
        assertFalse(cache.isSuppressed("https://x/a.jpg"))
        // 不同请求头是不同封面，不互相退避；退避封顶 30min。
        assertFalse(cache.isSuppressed("https://x/a.jpg", """{"Referer":"https://y/"}"""))
        assertEquals(60_000L, CoverNegativeCache.backoffMs(1))
        assertEquals(120_000L, CoverNegativeCache.backoffMs(2))
        assertEquals(30L * 60_000L, CoverNegativeCache.backoffMs(20))
    }

    @Test fun discoverySnapshotCodecRoundTripAndStripsSecrets() {
        val snapshot = DiscoverySnapshotCache.Snapshot(
            sourceId = "src1", category = "cat:1", selections = mapOf("sort" to "hot"),
            page = 2,
            books = listOf(
                Vod(vodId = "b1", vodName = "书一", vodPic = "https://x/1.jpg",
                    author = "甲", latest = "第9章", vodContent = "简".repeat(900),
                    vodPicHeaders = """{"Cookie":"secret"}""",
                    actions = "[{\"script\":\"evil\"}]",
                    vodPlayUrl = "第1章\$token"),
                Vod(vodId = "b1", vodName = "重复"),
                Vod(vodId = "", vodName = "无id"),
            ),
            savedAtMs = 123_456L)
        val encoded = DiscoverySnapshotCache.encode(snapshot)
        assertFalse(encoded.contains("secret"))
        assertFalse(encoded.contains("evil"))
        assertFalse(encoded.contains("token"))
        val decoded = DiscoverySnapshotCache.decode(encoded)!!
        assertEquals("src1", decoded.sourceId)
        assertEquals("cat:1", decoded.category)
        assertEquals(mapOf("sort" to "hot"), decoded.selections)
        assertEquals(2, decoded.page)
        assertEquals(1, decoded.books.size)
        assertEquals("书一", decoded.books[0].vodName)
        assertEquals(600, decoded.books[0].vodContent.length)
        assertEquals("", decoded.books[0].vodPicHeaders)
        assertNull(DiscoverySnapshotCache.decode("{oops"))
        assertNull(DiscoverySnapshotCache.decode("""{"v":2}"""))
    }

    @Test fun searchContinueCursorAdvancesOnlyOnSuccess() {
        val rules = SearchContinueRules
        var cursor = SearchContinueRules.SourceCursor()
        assertEquals(1, cursor.nextPage())
        // 第 1 页有新增、源声明还有下一页。
        cursor = rules.afterPage(cursor, 1, listEmpty = false, sourceHasNext = true, growth = 10)
        assertEquals(2, cursor.nextPage())
        assertFalse(cursor.exhausted)
        // 重复页连击一次不搜完，第二次搜完。
        cursor = rules.afterPage(cursor, 2, listEmpty = false, sourceHasNext = true, growth = 0)
        assertFalse(cursor.exhausted)
        cursor = rules.afterPage(cursor, 3, listEmpty = false, sourceHasNext = true, growth = 0)
        assertTrue(cursor.exhausted)
        assertNull(cursor.nextPage())
        // 空页 / 源声明无下一页立即搜完。
        assertTrue(rules.afterPage(SearchContinueRules.SourceCursor(), 1, true, true, 0).exhausted)
        assertTrue(rules.afterPage(SearchContinueRules.SourceCursor(), 1, false, false, 5).exhausted)
        assertTrue(rules.canContinue(listOf(cursor, SearchContinueRules.SourceCursor())))
        assertEquals(1, rules.remaining(listOf(cursor, SearchContinueRules.SourceCursor())))
    }

    @Test fun shelfUpdateJudgeBaselineAndGrowth() {
        fun vod(chapters: Int, latest: String = "") = Vod(
            vodId = "b", latest = latest,
            vodPlayFrom = "线路",
            vodPlayUrl = (1..chapters).joinToString("#") { "第${it}章\$u$it" })
        // 首检只建基线，不误报。
        val first = ShelfUpdateRules.judge(0, "", vod(100, "第100章"))
        assertFalse(first.hasUpdate)
        assertEquals(100, first.knownChapters)
        // 章数变多报更新；不变/变少不报且基线不回退。
        assertTrue(ShelfUpdateRules.judge(100, "第100章", vod(103)).hasUpdate)
        assertFalse(ShelfUpdateRules.judge(100, "第100章", vod(100)).hasUpdate)
        val shrunk = ShelfUpdateRules.judge(100, "第100章", vod(80))
        assertFalse(shrunk.hasUpdate)
        assertEquals(100, shrunk.knownChapters)
        // 无目录时退到最新章节名变化；两边缺一不判。
        assertTrue(ShelfUpdateRules.judge(0, "第9章", vod(0, "第10章")).hasUpdate)
        assertFalse(ShelfUpdateRules.judge(0, "第9章", vod(0, "第9章")).hasUpdate)
        assertFalse(ShelfUpdateRules.judge(0, "", vod(0, "第10章")).hasUpdate)
        // 多线路取最大集数。
        val multi = Vod(vodId = "b", vodPlayFrom = "A\$\$\$B",
            vodPlayUrl = "第1章\$a#第2章\$b\$\$\$第1章\$a")
        assertEquals(2, ShelfUpdateRules.chapterCount(multi))
    }

    @Test fun reviewKindPrecedenceIsSingleContract() {
        val kind = SourceCapability::reviewKindOfLabel
        assertEquals("chapter", kind("chapterReview"))
        assertEquals("chapter", kind("chapter comment"))
        assertEquals("chapter", kind("本章说"))
        assertEquals("paragraph", kind("paragraphReview"))
        assertEquals("paragraph", kind("paragraph review"))
        assertEquals("paragraph", kind("段评"))
        assertEquals("paragraph", kind("comment"))
        assertEquals("book", kind("bookReview"))
        assertEquals("book", kind("book comment"))
        assertEquals("book", kind("💬 书籍讨论 评论与回复 ›"))
        assertEquals("book", kind("review"))
        assertNull(kind("查看讨论"))
        assertNull(kind("chapterList"))
        assertNull(kind("书源功能"))
        // 定义键名走同一口径：chapterReview 不再误点亮书评。
        val caps = SourceCapability.parse(
            """{"bookSourceName":"x","bookSourceType":0,"chapterReview":"js"}""")
        assertTrue(caps.chapterReview)
        assertFalse(caps.bookReview)
    }

    @Test fun paginationPageAtGapAndBounds() {
        val pages = listOf(TextPage(0, 100), TextPage(120, 220), TextPage(220, 300))
        assertEquals(0, TextPagination.pageAt(pages, 0))
        assertEquals(0, TextPagination.pageAt(pages, 99))
        // 落在被过滤的空白间隙：进下一可读页。
        assertEquals(1, TextPagination.pageAt(pages, 110))
        assertEquals(2, TextPagination.pageAt(pages, 220))
        assertEquals(2, TextPagination.pageAt(pages, 9999))
        assertEquals(0, TextPagination.pageAt(emptyList(), 10))
    }
}
