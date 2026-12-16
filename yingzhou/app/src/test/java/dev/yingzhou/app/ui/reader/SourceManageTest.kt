package dev.yingzhou.app.ui.reader

import com.google.gson.JsonParser
import dev.yingzhou.app.reader.legado.SourceEditModel
import dev.yingzhou.app.reader.legado.SourceStatusFilter
import dev.yingzhou.app.reader.legado.dragTargetIndex
import dev.yingzhou.app.reader.legado.moved
import dev.yingzhou.app.reader.legado.sourceGroupCounts
import dev.yingzhou.app.reader.legado.sourceMatches
import org.junit.Assert.*
import org.junit.Test

class SourceManageTest {
    private val sample = """
        {"bookSourceName":"测试源","bookSourceUrl":"https://example.com","bookSourceGroup":"小说",
         "bookSourceType":0,"enabledExplore":true,"searchUrl":"/search?q={{key}}",
         "header":{"User-Agent":"UA"},"loginUi":[{"name":"账号","type":"text"}],
         "customButton":"keep-me","eventListener":true,
         "ruleSearch":{"bookList":".item","name":"a@text","unknownRule":"keep"},
         "ruleContent":{"content":"#content@text"}}
    """.trimIndent()

    @Test fun extractFlattensKnownFields() {
        val values = SourceEditModel.extract(sample)
        assertEquals("测试源", values["bookSourceName"])
        assertEquals("0", values["bookSourceType"])
        assertEquals("true", values["enabledExplore"])
        assertEquals(".item", values["ruleSearch.bookList"])
        assertTrue(values["header"].orEmpty().contains("User-Agent"))
        assertEquals("", values["ruleToc.chapterList"])
    }

    @Test fun applyPreservesUnknownAndTypes() {
        val values = SourceEditModel.extract(sample).toMutableMap()
        values["bookSourceName"] = "改名源"
        values["ruleSearch.name"] = "b@text"
        values["enabledExplore"] = "false"
        values["bookSourceType"] = "2"
        values["ruleToc.chapterList"] = ".toc a"
        val out = JsonParser.parseString(SourceEditModel.apply(sample, values)).asJsonObject
        assertEquals("改名源", out.get("bookSourceName").asString)
        assertEquals("keep-me", out.get("customButton").asString)
        assertTrue(out.get("eventListener").asBoolean)
        assertEquals("keep", out.getAsJsonObject("ruleSearch").get("unknownRule").asString)
        assertFalse(out.get("enabledExplore").asBoolean)
        assertEquals(2, out.get("bookSourceType").asInt)
        assertEquals(".toc a", out.getAsJsonObject("ruleToc").get("chapterList").asString)
        assertTrue(out.get("header").isJsonObject)
        assertTrue(out.get("loginUi").isJsonArray)
    }

    @Test fun applyBlankRemovesFieldAndEmptyRuleObject() {
        val values = SourceEditModel.extract(sample).toMutableMap()
        values["ruleContent.content"] = ""
        values["searchUrl"] = "  "
        val out = JsonParser.parseString(SourceEditModel.apply(sample, values)).asJsonObject
        assertFalse(out.has("ruleContent"))
        assertFalse(out.has("searchUrl"))
    }

    @Test fun validateCatchesErrorsAndWarnings() {
        val bad = SourceEditModel.extract(sample).toMutableMap()
        bad["bookSourceName"] = ""
        bad["bookSourceType"] = "9"
        bad["header"] = "{broken"
        val result = SourceEditModel.validate(bad)
        assertFalse(result.ok)
        assertEquals(3, result.errors.size)

        val warn = SourceEditModel.extract(sample).toMutableMap()
        warn["ruleSearch.bookList"] = ""
        warn["ruleContent.content"] = ""
        val warned = SourceEditModel.validate(warn)
        assertTrue(warned.ok)
        assertEquals(2, warned.warnings.size)
        assertTrue(SourceEditModel.validate(SourceEditModel.extract(sample)).ok)
    }

    @Test fun duplicateGetsUniqueNameAndUrl() {
        val copy = JsonParser.parseString(SourceEditModel.duplicate(
            sample, setOf("https://example.com#yingzhou-copy"), setOf("测试源 副本"))).asJsonObject
        assertEquals("测试源 副本2", copy.get("bookSourceName").asString)
        assertEquals("https://example.com#yingzhou-copy-2", copy.get("bookSourceUrl").asString)
        assertEquals("keep-me", copy.get("customButton").asString)
    }

    @Test fun groupCountsAndMatching() {
        assertEquals(listOf("小说" to 2, "未分组" to 1),
            sourceGroupCounts(listOf("小说", "", "小说")))
        assertTrue(sourceMatches("番茄小说", "小说", "LEGADO", true, true,
            "番茄", "小说", SourceStatusFilter.LOGIN))
        assertFalse(sourceMatches("番茄小说", "小说", "LEGADO", false, true,
            "", null, SourceStatusFilter.ENABLED))
        assertTrue(sourceMatches("脚本源", "", "PYTHON", true, false,
            "python", "未分组", SourceStatusFilter.PYTHON))
        assertFalse(sourceMatches("脚本源", "", "PYTHON", true, false,
            "json", null, SourceStatusFilter.ALL))
    }

    @Test fun dragReorderMath() {
        assertEquals(2, dragTargetIndex(0, 210f, 100f, 5))
        assertEquals(0, dragTargetIndex(1, -160f, 100f, 5))
        assertEquals(4, dragTargetIndex(3, 999f, 100f, 5))
        assertEquals(listOf("b", "c", "a"), moved(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("a", "b"), moved(listOf("a", "b"), 0, 0))
    }

    @Test fun exportFileNameIsProviderSafe() {
        assertEquals("番茄_小说_源", SourceEditModel.exportFileName("番茄/小说:源"))
        assertEquals("书源", SourceEditModel.exportFileName("..."))
        assertEquals("书源", SourceEditModel.exportFileName("  "))
        assertEquals("a_b_c", SourceEditModel.exportFileName("a*b?c"))
        assertTrue(SourceEditModel.exportFileName("长".repeat(100)).length <= 60)
        assertFalse(SourceEditModel.exportFileName("name. ").endsWith("."))
    }

    @Test fun tabsCoverAllRuleSections() {
        assertEquals(listOf("基本", "搜索", "发现", "详情", "目录", "正文", "高级"),
            SourceEditModel.tabs)
        SourceEditModel.tabs.forEach { tab ->
            assertTrue(tab, SourceEditModel.fieldsOf(tab).isNotEmpty())
        }
        val paths = SourceEditModel.fields.map { it.path }
        assertEquals(paths.size, paths.toSet().size)
    }

    @Test fun editorSectionsGroupFieldsArchiveStyle() {
        assertEquals(listOf("基本信息", "请求", "登录", "会话"),
            SourceEditModel.sectionsOf("基本").map { it.first })
        assertEquals(listOf("搜索入口", "列表规则", "条目规则"),
            SourceEditModel.sectionsOf("搜索").map { it.first })
        assertEquals(listOf("发现入口", "列表规则", "条目规则"),
            SourceEditModel.sectionsOf("发现").map { it.first })
        // Grouping is presentation only: same fields, same order, every tab.
        SourceEditModel.tabs.forEach { tab ->
            assertEquals(tab, SourceEditModel.fieldsOf(tab).map { it.path },
                SourceEditModel.sectionsOf(tab).flatMap { it.second }.map { it.path })
            assertTrue(tab, SourceEditModel.sectionsOf(tab).all { it.second.isNotEmpty() })
        }
    }
}
