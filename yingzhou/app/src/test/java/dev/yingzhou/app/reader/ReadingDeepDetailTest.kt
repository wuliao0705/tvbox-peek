package dev.yingzhou.app.reader

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.bookshelf.ReadingShelfRules
import dev.yingzhou.app.reader.bookshelf.ShelfBook
import dev.yingzhou.app.reader.local.LocalBookRules
import dev.yingzhou.app.reader.local.TxtChapterRules
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A组深化细节（2026-12-17）：漫画/书签/替换/搜索/书架标签/偏好解码/本地书/续页游标。 */
class ReadingDeepDetailTest {

    @Test fun comicDoublePageStepAlignsToSpread() {
        assertEquals(4, ComicRules.step(ComicMode.DOUBLE_PAGE, 5, 6, true))
        assertEquals(4, ComicRules.step(ComicMode.DOUBLE_PAGE, 4, 6, true))
        assertEquals(2, ComicRules.step(ComicMode.DOUBLE_PAGE, 5, 6, false))
        assertEquals(6, ComicRules.step(ComicMode.DOUBLE_PAGE, 4, 7, true))
        assertEquals(0, ComicRules.step(ComicMode.DOUBLE_PAGE, 1, 7, false))
    }

    @Test fun comicPreloadSameFromEitherSpreadPage() {
        val prefs = ComicPrefs(mode = ComicMode.DOUBLE_PAGE, preloadAhead = 2, preloadBehind = 1)
        assertEquals(ComicRules.preloadPages(prefs, 2, 20), ComicRules.preloadPages(prefs, 3, 20))
        assertEquals(listOf(4, 1, 5), ComicRules.preloadPages(prefs, 2, 20))
    }

    @Test fun comicRestoreSameTotalIsIdentity() {
        assertEquals(29, ComicRules.restorePage(29, 100, 100))
        assertEquals(49, ComicRules.restorePage(99, 100, 50))
    }

    @Test fun bookmarkFallbackIdIncludesGroupAndAddEvictsOldest() {
        val a = BookmarkRules.create("", 0, 1, "一", "正文正文", 0, createdAt = 7)
        val b = BookmarkRules.create("", 1, 1, "一", "正文正文", 0, createdAt = 7)
        assertTrue(a.id != b.id)
        val full = (1..200).map {
            BookmarkRules.create("id$it", 0, it, "第${it}章", "正文", 0, createdAt = it.toLong())
        }
        val added = BookmarkRules.add(full,
            BookmarkRules.create("new", 0, 0, "序", "正文", 0, createdAt = 999))
        assertEquals(200, added.size)
        assertTrue(added.any { it.id == "new" })
        assertFalse(added.any { it.id == "id1" })
    }

    @Test fun bookmarkDecodeRepairsDuplicateIds() {
        val bm = BookmarkRules.create("dup", 0, 1, "一", "正文", 0)
        val decoded = BookmarkRules.decode(BookmarkRules.encode(listOf(bm, bm.copy(episodeIndex = 2))))
        assertEquals(2, decoded.map { it.id }.distinct().size)
    }

    @Test fun replaceUpsertKeepsOrderAndGrowthBudget() {
        val rules = listOf(ReplaceRule("1", "A", "B"), ReplaceRule("2", "B", "C"))
        val updated = ReplaceRules.upsert(rules, ReplaceRule("1", "X", "B"))
        assertEquals(listOf("1", "2"), updated.map { it.id })
        assertEquals("C", ReplaceRules.apply("X", updated))
        val bomb = (1..20).map { ReplaceRule("$it", "a", "aa") }
        val out = ReplaceRules.apply("a".repeat(600), bomb)
        assertTrue(out.length <= 600 + ReplaceRules.MAX_GROWTH_CHARS)
        assertEquals("广告 ", ReplaceRules.apply("广告 ", listOf(ReplaceRule("1", "广告", ""))))
    }

    @Test fun replaceNormalizeRejectsOverlongRegex() {
        assertNull(ReplaceRules.normalize(ReplaceRule("1", "a".repeat(199) + "()", isRegex = true)))
        assertTrue(ReplaceRules.normalize(ReplaceRule("1", "a".repeat(300))) != null)
    }

    @Test fun searchBudgetZeroIsEmpty() {
        assertTrue(ReaderSearchRules.inChapter("abcabc", "a", 0).isEmpty())
        assertTrue(ReaderSearchRules.inTitles(listOf(listOf("第一章")), "一", 0).isEmpty())
        assertEquals(2, ReaderSearchRules.inChapter("abcabc", "a", 5).size)
    }

    @Test fun speechAbsorbsClosingQuote() {
        val text = "他说“走。”然后继续走下去，走得很远很远很远。"
        val chunk = SpeechSegments.next(text, 0, limit = 12)
        assertTrue(chunk!!.text.contains("”"))
    }

    @Test fun shelfTagsCaseInsensitive() {
        fun book(id: String, type: String) = ShelfBook(
            key = id, vod = Vod(vodId = id, vodName = id, typeName = type),
            origin = RecommendationSnapshot("s", "", "", "LEGADO", null), sourceName = "源",
            createdAt = 0, updatedAt = 0)
        val tags = ReadingShelfRules.shelfTags(listOf(book("a", "Fantasy"), book("b", "fantasy")))
        assertEquals(1, tags.size)
        assertEquals(2, tags[0].second)
    }

    @Test fun searchHistorySanitize() {
        assertEquals(listOf("Book"), sanitizeSearchHistory(listOf("Book", "book", "  ")))
        assertEquals(listOf("a b"), sanitizeSearchHistory(listOf("a\nb")))
        val emoji = "x".repeat(79) + "😀😀"
        val cleaned = sanitizeSearchHistory(listOf(emoji)).single()
        assertFalse(cleaned.last().isHighSurrogate())
    }

    @Test fun upgradeDecodeHardening() {
        val fallback = ReaderProgressStore.Settings()
        val decoded = ReaderUpgradeRules.decode(
            "NaN|1.6|3|true|0|0.3|0|415|2|0|BOGUS|FAST|1|x", fallback)
        assertEquals(fallback.size, decoded.size)
        assertEquals(fallback.serif, decoded.serif)
        assertEquals(false, decoded.horizontal)
        assertEquals(fallback.pageMode, decoded.pageMode)
        assertEquals("FAST", decoded.pageSpeed)
        assertEquals(fallback.infoVisible, decoded.infoVisible)
        assertTrue(ReaderUpgradeRules.clamp(fallback.copy(size = Float.NaN)).size.isFinite())
    }

    @Test fun txtChaptersDropTocDuplicatesAndFullWidth() {
        val text = "第一章 开始\n第二章 继续\n第一章 开始\n正文内容正文内容。\n第二章 继续\n更多正文更多正文。"
        val chapters = TxtChapterRules.index(text)
        assertEquals(listOf("第一章 开始", "第二章 继续"), chapters.map { it.title })
        val full = TxtChapterRules.index("第１章 全角\n正文正文正文。")
        assertEquals(1, full.size)
    }

    @Test fun epubLinearNoSkippedAndAttrNotDataId() {
        val opf = """<package><metadata><dc:title>书</dc:title></metadata>
            <manifest><item id="c1" href="a.xhtml"/><item data-id="x" id="c2" href="b.xhtml"/>
            <item id="cover" href="cover.xhtml"/></manifest>
            <spine><itemref idref="cover" linear="no"/><itemref idref="c1"/><itemref idref="c2"/></spine></package>"""
        val entries = mapOf(
            "META-INF/container.xml" to
                """<container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>"""
                    .toByteArray(),
            "content.opf" to opf.toByteArray(),
            "a.xhtml" to "<h1>一</h1><p>正文</p>".toByteArray(),
            "b.xhtml" to "<h1>二</h1><p>正文</p>".toByteArray(),
            "cover.xhtml" to "<p>封面</p>".toByteArray(),
        )
        val book = LocalBookRules.parseEpub(entries)
        assertEquals(listOf("一", "二"), book.chapters.map { it.title })
    }

    @Test fun searchCursorRejectsStaleCallbacks() {
        val c0 = SearchContinueRules.SourceCursor()
        val c1 = SearchContinueRules.afterPage(c0, 1, false, true, growth = 5)
        assertEquals(2, c1.nextPage())
        assertEquals(c1, SearchContinueRules.afterPage(c1, 1, false, true, growth = 0))
        assertEquals(c1, SearchContinueRules.afterPage(c1, 3, false, true, growth = 0))
        val done = SearchContinueRules.afterPage(c1, 2, true, false, growth = 0)
        assertTrue(done.exhausted)
        assertEquals(done, SearchContinueRules.afterPage(done, 3, false, true, growth = 9))
    }

    @Test fun mergeHitsKeepsRichestSameId() {
        val hits = listOf(
            SearchHit("s", "源", "1", "书", "作者", richness = 1, payload = "简"),
            SearchHit("s", "源", "2", "别书", "作者", richness = 1, payload = "别"),
            SearchHit("s", "源", "1", "书", "作者", richness = 9, payload = "全"),
        )
        val merged = mergeSearchHits(hits)
        assertEquals("全", merged[0].primary.payload)
        assertEquals(2, merged.size)
    }

    @Test fun rankBadgeOverflowSafe() {
        assertEquals("99+", rankBadgeLabel(Int.MAX_VALUE))
        assertEquals("", rankBadgeLabel(-1))
        assertEquals("99", rankBadgeLabel(98))
    }

    @Test fun onShelfAuthorMismatchNotMatchedByName() {
        val shelf = listOf(ShelfIdentity("s1", "b1", "同名书", "甲"))
        assertFalse(isOnShelf(ShelfIdentity("s1", "b2", "同名书", "乙"), shelf))
        assertTrue(isOnShelf(ShelfIdentity("s1", "b2", "同名书", ""), shelf))
        assertTrue(isOnShelf(ShelfIdentity("s1", "b1", "同名书", "乙"), shelf))
    }

    @Test fun loadRulesOverflowAndRetryGuards() {
        assertFalse(LegadoLoadRules.shouldAutoRetry(LoadFailureKind.AUTH, -1))
        assertEquals(listOf(1, 2, 3), LegadoLoadRules.preloadWindow(0, 4, Int.MAX_VALUE, 0))
        assertEquals(listOf(1, 2, 3), LegadoLoadRules.downloadWindow(1, 4, Int.MAX_VALUE))
    }

    @Test fun txtBlankPrefaceAndExactTitleStrip() {
        val chapters = TxtChapterRules.index("\n\n第一章 开始\n正文正文正文。")
        assertEquals(listOf("第一章 开始"), chapters.map { it.title })
        val ref = LocalBookRules.ChapterRef("正文", 0, 10)
        assertEquals("正文首行\n第二行", LocalBookRules.txtChapterText("正文首行\n第二行", ref.copy(end = 9)))
    }
}
