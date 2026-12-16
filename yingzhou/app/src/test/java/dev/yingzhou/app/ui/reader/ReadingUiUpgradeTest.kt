package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.reader.legado.SourceCapability
import dev.yingzhou.app.reader.ReadingMode
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.reader.parseSearchHistory
import dev.yingzhou.app.subscription.TvBoxJson
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReadingUiUpgradeTest {
    @Test fun symbolOnlyHeadingsAndCategoriesAreFiltered() {
        val widgets = listOf(
            DiscoverItem("control:0", "首页", width = 1f),
            DiscoverItem("cat:0", "最近更新", "u1"),
            DiscoverItem("control:2", "——", width = 1f),
            DiscoverItem("cat:1", "电影", "u2"),
            DiscoverItem("control:4", "——", width = 1f),
            DiscoverItem("cat:2", "——", "u3"),
            DiscoverItem("cat:3", "连续剧", "u4"),
        )
        val filters = discoveryFilters(widgets, emptyList())
        assertEquals(listOf("首页"), filters.facets.map { it.title })
        assertEquals(listOf("最近更新", "电影", "连续剧"),
            filters.facets.single().entries.map { it.label })
        val fromClasses = discoveryFilters(emptyList(), listOf(
            VodClass("1", "电影", section = "——"),
            VodClass("2", "——", section = "——"),
            VodClass("3", "", section = "榜单"),
            VodClass("4", "连续剧", section = "···"),
        ))
        assertEquals(listOf("分类"), fromClasses.facets.map { it.title })
        assertEquals(listOf("电影", "连续剧"),
            fromClasses.facets.single().entries.map { it.label })
    }

    @Test fun discoverParseSalvagesWrapperAndStringRowsKeepingOrdinals() {
        val wrapped = DiscoverItem.parse(
            """{"items":[{"title":"玄幻","url":"a"},{"title":"都市","url":"b"}]}""")
        assertEquals(listOf("cat:0", "cat:1"), wrapped.map { it.id })
        val mixed = DiscoverItem.parse(
            """[{"title":"玄幻","url":"a"},"都市::b",{"name":"历史","href":"c"}]""")
        assertEquals("cat:0", mixed[0].id)
        assertEquals("都市", mixed[1].title)
        assertFalse(mixed[1].id.startsWith("cat:"))
        assertEquals("cat:1", mixed[2].id)
        assertEquals("历史", mixed[2].title)
        assertTrue(DiscoverItem.parse("not json at all").isNotEmpty())
        assertTrue(DiscoverItem.parse("").isEmpty())
    }

    @Test fun bookListSalvagesContainersAndAliases() {
        val data = JSONObject(
            """{"data":{"books":[{"bookUrl":"u1","bookName":"书一","author":"甲","coverUrl":"c1","kind":"玄幻","wordCount":"10万字"}]}}""")
        val books = TvBoxJson.list(data)
        assertEquals(1, books.size)
        assertEquals("u1", books[0].vodId)
        assertEquals("书一", books[0].vodName)
        assertEquals("甲", books[0].author)
        assertEquals("玄幻", books[0].typeName)
        val canonical = TvBoxJson.list(JSONObject(
            """{"list":[{"vod_id":"v1","vod_name":"影视"}]}"""))
        assertEquals("v1", canonical[0].vodId)
        assertTrue(TvBoxJson.list(JSONObject("""{"msg":"x"}""")).isEmpty())
    }

    @Test fun structureMismatchBecomesDiagnosticWithNextStep() {
        val message = readingHubFailureMessage("分类加载", timeout = false, cancelled = false,
            stage = null, detail = "发现列表结构不匹配 line 275", loginCategory = false)
        assertTrue(message.contains("结构与规则不匹配"))
        assertTrue(message.contains("275"))
        assertTrue(message.contains("切换书源"))
        assertNull(readingStructureDiagnostic("HTTP 500"))
        assertNull(readingStructureDiagnostic(null))
    }

    @Test fun readingModeAndSearchHistoryRoundTrip() {
        assertEquals(ReadingMode.FAST, ReadingMode.from(null))
        assertEquals(ReadingMode.FAST, ReadingMode.from("bogus"))
        assertEquals(ReadingMode.COREAD, ReadingMode.from("COREAD"))
        assertEquals(listOf("斗破", "凡人"), parseSearchHistory("斗破\n凡人\n斗破\n"))
        assertTrue(parseSearchHistory(null).isEmpty())
    }

    @Test fun classesStillFeedFacetsWhenNoWidgets() {
        val filters = discoveryFilters(emptyList(),
            listOf(VodClass("1", "玄幻", section = "分类"), VodClass("2", "都市", section = "分类")))
        assertEquals(1, filters.facets.size)
        assertEquals(2, filters.facets[0].entries.size)
    }

    @Test fun cardTagsAndFactsDropSyntheticRemarkDuplicates() {
        // Legado runtime synthesises vod_remarks = kind + wordCount.
        val book = Vod(vodName = "测试书", author = "甲", typeName = "玄幻·热血",
            wordCount = "10万字", vodRemarks = "玄幻·热血 · 10万字 · 连载中",
            latest = "第9章", updateTime = "2026-12-16")
        assertEquals(listOf("玄幻", "热血", "10万字", "连载中"), readingCardTags(book))
        val facts = readingFacts(book, "示例源", ReadingFormat("文字", "章", "章节目录", "阅读"))
        assertEquals("文字 · 玄幻·热血 · 10万字 · 连载中", facts)
        // English kind phrases are not split on spaces.
        val english = book.copy(typeName = "Science Fiction", vodRemarks = "Science Fiction")
        assertEquals(listOf("Science Fiction", "10万字"), readingCardTags(english))
    }

    @Test fun detailFactsGateBySourceCapability() {
        val book = Vod(vodName = "测试书", author = "甲", typeName = "玄幻",
            wordCount = "10万字", latest = "第9章", updateTime = "2026-12-16",
            vodContent = "简介", vodRemarks = "玄幻 · 10万字")
        // Source declares only name+toc in detail and author in search:
        // kind/wordCount/latest/updateTime data must not be shown.
        val caps = SourceCapability.parse("""
            {"ruleSearch":{"bookList":".i","name":".t@text","author":".a@text"},
             "ruleBookInfo":{"name":"h1@text","tocUrl":"a@href"}}
        """.trimIndent())
        assertEquals(listOf("作者 · 甲"), readingDetailFacts(book, caps))
        assertFalse(readingIntroVisible(book, caps, false))
        assertTrue(readingIntroVisible(book, caps, true))
        // No definition (Python/CMS): non-blank fields show as before.
        val unknown = SourceCapability.parse(null)
        assertEquals(listOf("作者 · 甲", "分类 · 玄幻", "字数 · 10万字",
            "最新 · 第9章", "更新时间 · 2026-12-16"), readingDetailFacts(book, unknown))
        assertTrue(readingIntroVisible(book, unknown, false))
    }
}
