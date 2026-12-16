package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 包C：书签 / 替换净化 / 正文搜索 / 亮度·自动翻页·点击区 / 缓存管理纯规则。 */
class ReaderToolsRulesTest {

    // 书签
    @Test fun bookmarkCreateClampsAndExcerpts() {
        val text = "第一章。他推开门，看见院子里站着一个人。那人回过头来，微微一笑。"
        val bm = BookmarkRules.create("b1", 0, 2, "第3章", text, offset = 9999, note = " 名场面 ")
        assertEquals(text.length, bm.offset)
        assertEquals(1f, bm.fraction)
        assertEquals("名场面", bm.note)
        assertTrue(bm.excerpt.isNotBlank())
        val start = BookmarkRules.create("b2", 0, 0, "", "", offset = 5)
        assertEquals(0, start.offset); assertEquals(0f, start.fraction)
    }

    @Test fun bookmarkAddDedupesSameSpotAndSorts() {
        val a = BookmarkRules.create("a", 0, 5, "五", "正文正文正文", 3)
        val b = BookmarkRules.create("b", 0, 1, "一", "正文正文正文", 3)
        val a2 = a.copy(id = "a2", note = "更新")
        val list = BookmarkRules.add(BookmarkRules.add(listOf(a), b), a2)
        assertEquals(listOf("b", "a2"), list.map { it.id })
        assertEquals(listOf("b"), BookmarkRules.remove(list, "a2").map { it.id })
    }

    @Test fun bookmarkCodecRoundTripWithSeparators() {
        val bm = ReaderBookmark("id\t1", 1, 2, "标题\n换行", 42, 0.5f, "摘录\t含制表", "备注\n两行", 123L)
        assertEquals(listOf(bm), BookmarkRules.decode(BookmarkRules.encode(listOf(bm))))
        assertEquals(emptyList<ReaderBookmark>(), BookmarkRules.decode("garbage"))
        assertEquals(emptyList<ReaderBookmark>(), BookmarkRules.decode(null))
    }

    // 替换净化
    @Test fun replaceLiteralSequentialAndDisabled() {
        val rules = listOf(
            ReplaceRule("1", "本站首发", ""),
            ReplaceRule("2", "他", "她", enabled = false),
            ReplaceRule("3", "错字", "对字"),
        )
        assertEquals("他说对字。", ReplaceRules.apply("本站首发他说错字。", rules))
        assertEquals(2, ReplaceRules.countHits("错字错字", rules[2]))
    }

    @Test fun replaceRegexLiteralReplacementAndInvalidSkipped() {
        val regex = ReplaceRule("r", "第\\d+章", "\$标题", isRegex = true)
        assertEquals("\$标题 开始", ReplaceRules.apply("第12章 开始", listOf(regex)))
        val invalid = ReplaceRule("bad", "([", "x", isRegex = true)
        assertEquals(false, ReplaceRules.isValid(invalid))
        assertEquals("原文", ReplaceRules.apply("原文", listOf(invalid)))
        assertEquals(0, ReplaceRules.countHits("原文", invalid))
    }

    @Test fun replaceNeverBlanksChapterAndNormalize() {
        assertEquals("全文", ReplaceRules.apply("全文", listOf(ReplaceRule("1", "全文", ""))))
        assertNull(ReplaceRules.normalize(ReplaceRule("1", "")))
        val list = ReplaceRules.upsert(emptyList(), ReplaceRule("1", "a", "b"))
        assertEquals(1, list.size)
        assertEquals(list, ReplaceRules.decode(ReplaceRules.encode(list)))
    }

    // 正文搜索
    @Test fun searchInChapterHitsAndSnippets() {
        val text = "他推开门。她推开窗。他又推开门。"
        val hits = ReaderSearchRules.inChapter(text, "推开")
        assertEquals(3, hits.size)
        assertEquals(text.indexOf("推开"), hits[0].offset)
        assertTrue(hits.all { it.snippet.contains("推开") })
        assertEquals(emptyList<ReaderTextHit>(), ReaderSearchRules.inChapter(text, "  "))
        assertEquals(1, ReaderSearchRules.inChapter("aaa", "aa").size) // 非重叠：命中 0 后从 2 继续，无第二处
    }

    @Test fun searchInTitlesAcrossGroups() {
        val groups = listOf(listOf("第一章 起", "第二章 承"), listOf("番外 转"))
        val hits = ReaderSearchRules.inTitles(groups, "章")
        assertEquals(2, hits.size)
        assertEquals(ReaderTitleHit(1, 0, "番外 转"), ReaderSearchRules.inTitles(groups, "番外").single())
        assertEquals(0.5f, ReaderSearchRules.fraction(5, 10))
        assertEquals(0f, ReaderSearchRules.fraction(5, 0))
    }

    // 亮度 / 自动翻页 / 点击区
    @Test fun comfortNormalizationAndBrightness() {
        val wild = ReaderComfortSettings(false, brightness = 5f, autoFlipEnabled = true, autoFlipSeconds = 999)
        assertEquals(1f, wild.normalized().brightness)
        assertEquals(120, wild.normalized().autoFlipSeconds)
        assertEquals(-1f, ReaderComfortRules.windowBrightness(ReaderComfortSettings()))
        assertEquals(0.05f, ReaderComfortRules.windowBrightness(
            ReaderComfortSettings(followSystemBrightness = false, brightness = 0f)))
    }

    @Test fun autoFlipSteps() {
        val on = ReaderComfortSettings(autoFlipEnabled = true)
        assertEquals(ReaderComfortRules.AutoFlipStep.Seek(0.25f),
            ReaderComfortRules.autoFlipStep(on, paged = true, page = 1, pages = 4))
        assertEquals(ReaderComfortRules.AutoFlipStep.NextChapter,
            ReaderComfortRules.autoFlipStep(on, paged = true, page = 4, pages = 4))
        assertEquals(ReaderComfortRules.AutoFlipStep.None,
            ReaderComfortRules.autoFlipStep(on, paged = false, page = 1, pages = 4))
        assertEquals(ReaderComfortRules.AutoFlipStep.None,
            ReaderComfortRules.autoFlipStep(ReaderComfortSettings(), paged = true, page = 1, pages = 4))
    }

    @Test fun zonePresetsAllKeepMenu() {
        ReaderComfortRules.ZonePreset.entries.forEach { preset ->
            assertEquals(9, preset.zones.size)
            assertTrue(InkAction.MENU in preset.zones)
            assertEquals(preset, ReaderComfortRules.presetOf(preset.zones))
        }
        assertEquals(ReaderComfortRules.ZonePreset.CLASSIC.zones,
            ReaderComfortRules.validZones(List(9) { InkAction.NEXT }))
    }

    // 缓存管理
    @Test fun cacheStatsAndHumanBytes() {
        val entries = listOf(
            CacheEntry("a", 1024, 100), CacheEntry("b", 2048, 300), CacheEntry("c", 512, 200))
        val stats = ReaderCacheRules.stats(entries)
        assertEquals(3, stats.chapters)
        assertEquals(3584L, stats.totalBytes)
        assertEquals(100L, stats.oldestAt); assertEquals(300L, stats.newestAt)
        assertEquals("512 B", ReaderCacheRules.humanBytes(512))
        assertEquals("1.0 KB", ReaderCacheRules.humanBytes(1024))
        assertEquals("12.3 MB", ReaderCacheRules.humanBytes((12.3 * 1024 * 1024).toLong()))
        assertEquals(0, ReaderCacheRules.stats(emptyList()).chapters)
    }

    @Test fun cacheCleanupPlanKeepsNewestAndRespectsBytes() {
        val entries = (1..5).map { CacheEntry("f$it", 100L, it.toLong()) }
        assertEquals(listOf("f1", "f2", "f3"),
            ReaderCacheRules.cleanupPlan(entries, keepNewest = 2).map { it.name })
        // 字节上限 250：保留最新两章（200）后第三章超限被清
        assertEquals(listOf("f1", "f2", "f3"),
            ReaderCacheRules.cleanupPlan(entries, keepNewest = 5, maxBytes = 250).map { it.name })
        assertEquals(emptyList<CacheEntry>(),
            ReaderCacheRules.cleanupPlan(entries.take(1), keepNewest = 0))
        // keepNewest=0 也至少保最新一章
        assertEquals(4, ReaderCacheRules.cleanupPlan(entries, keepNewest = 0).size)
    }
}
