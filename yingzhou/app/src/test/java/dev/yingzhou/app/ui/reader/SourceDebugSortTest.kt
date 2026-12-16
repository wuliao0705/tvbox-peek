package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.reader.legado.DebugOutcome
import dev.yingzhou.app.reader.legado.DebugStage
import dev.yingzhou.app.reader.legado.DebugStatus
import dev.yingzhou.app.reader.legado.SourceEditModel
import dev.yingzhou.app.reader.legado.SourceSortKey
import dev.yingzhou.app.reader.legado.SourceSortMode
import dev.yingzhou.app.reader.legado.defaultAscending
import dev.yingzhou.app.reader.legado.editGroups
import dev.yingzhou.app.reader.legado.parseChapterEntries
import dev.yingzhou.app.reader.legado.parseGroups
import dev.yingzhou.app.reader.legado.parseReadingJson
import dev.yingzhou.app.reader.legado.pinToEdge
import dev.yingzhou.app.reader.legado.runDebugChain
import dev.yingzhou.app.reader.legado.sortedByMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SourceDebugSortTest {
    private var tick = 0L
    private fun clock() = tick.also { tick += 10 }

    @Test fun debugChainWalksAllStages() = runBlocking {
        val seen = mutableListOf<DebugStage>()
        val steps = runDebugChain(::clock,
            validate = { DebugOutcome("ok", next = "ok") },
            search = { DebugOutcome("3 本", next = "book1") },
            detail = { id -> assertEquals("book1", id); DebugOutcome("详情", next = "第一章\$t1#第二章\$t2") },
            toc = { payload ->
                val chapters = parseChapterEntries(payload)
                DebugOutcome("${chapters.size} 章", next = chapters.first().second)
            },
            content = { token -> assertEquals("t1", token); DebugOutcome("正文", next = "ok") },
            onStep = { seen += it.stage })
        assertEquals(DebugStage.entries, steps.map { it.stage })
        assertTrue(steps.all { it.status == DebugStatus.OK })
        assertEquals(steps.map { it.stage }, seen)
        assertTrue(steps.all { it.elapsedMs == 10L })
    }

    @Test fun debugChainStopsAtEmptySearch() = runBlocking {
        val steps = runDebugChain(::clock,
            validate = { DebugOutcome("ok", next = "ok") },
            search = { DebugOutcome("无", empty = true) },
            detail = { error("must not run") },
            toc = { error("must not run") },
            content = { error("must not run") })
        assertEquals(listOf(DebugStatus.OK, DebugStatus.EMPTY, DebugStatus.SKIPPED,
            DebugStatus.SKIPPED, DebugStatus.SKIPPED), steps.map { it.status })
    }

    @Test fun debugChainValidationFailureSkipsNetwork() = runBlocking {
        val steps = runDebugChain(::clock,
            validate = { DebugOutcome("校验未通过", listOf("· 名称无效")) },
            search = { error("must not run") },
            detail = { error("must not run") },
            toc = { error("must not run") },
            content = { error("must not run") })
        assertEquals(DebugStatus.EMPTY, steps.first().status)
        assertTrue(steps.drop(1).all { it.status == DebugStatus.SKIPPED })
    }

    @Test fun debugChainStageFailureIsLoggedAndSkipsRest() = runBlocking {
        val steps = runDebugChain(::clock,
            validate = { DebugOutcome("ok", next = "ok") },
            search = { DebugOutcome("1 本", next = "b") },
            detail = { throw IllegalStateException("详情规则炸了") },
            toc = { error("must not run") },
            content = { error("must not run") })
        assertEquals(DebugStatus.FAILED, steps[2].status)
        assertEquals("详情规则炸了", steps[2].summary)
        assertEquals(listOf(DebugStatus.SKIPPED, DebugStatus.SKIPPED),
            steps.drop(3).map { it.status })
    }

    @Test fun chapterEntriesParse() {
        assertEquals(listOf("第一章" to "tok$1", "第二章" to "tok2"),
            parseChapterEntries("第一章\$tok\$1#第二章\$tok2"))
        assertTrue(parseChapterEntries("").isEmpty())
        assertTrue(parseChapterEntries("无分隔#\$only-token#标题\$").isEmpty())
    }

    private data class Row(val id: String, val key: SourceSortKey)
    private val rows = listOf(
        Row("a", SourceSortKey("banana", 300, 5, 0)),
        Row("b", SourceSortKey("Apple", null, 9, 1)),
        Row("c", SourceSortKey("cherry", 100, 5, 2)),
        Row("d", SourceSortKey("date", 200, 1, 3)),
    )
    private fun ids(mode: SourceSortMode, asc: Boolean) =
        sortedByMode(rows, mode, asc) { it.key }.map { it.id }

    @Test fun sortModesAndDirections() {
        assertEquals(listOf("a", "b", "c", "d"), ids(SourceSortMode.MANUAL, true))
        assertEquals(listOf("d", "c", "b", "a"), ids(SourceSortMode.MANUAL, false))
        assertEquals(listOf("b", "a", "c", "d"), ids(SourceSortMode.NAME, true))
        assertEquals(listOf("d", "c", "a", "b"), ids(SourceSortMode.NAME, false))
        // Unmeasured respond time stays last in both directions.
        assertEquals(listOf("c", "d", "a", "b"), ids(SourceSortMode.RESPOND_TIME, true))
        assertEquals(listOf("a", "d", "c", "b"), ids(SourceSortMode.RESPOND_TIME, false))
        // Weight ties (a/c both 5) fall back to manual rank.
        assertEquals(listOf("b", "a", "c", "d"), ids(SourceSortMode.WEIGHT, false))
        assertEquals(listOf("d", "a", "c", "b"), ids(SourceSortMode.WEIGHT, true))
        assertFalse(defaultAscending(SourceSortMode.WEIGHT))
        assertTrue(defaultAscending(SourceSortMode.RESPOND_TIME))
    }

    @Test fun pinAndGroupRules() {
        val order = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("b", "d", "a", "c", "e"), pinToEdge(order, setOf("d", "b"), top = true))
        assertEquals(listOf("a", "c", "e", "b", "d"), pinToEdge(order, setOf("d", "b"), top = false))
        assertEquals(order, pinToEdge(order, emptySet(), top = true))
        assertEquals(listOf("小说", "漫画"), parseGroups("小说，漫画;小说"))
        assertEquals("小说,漫画,精选", editGroups("小说,漫画", listOf("精选", "小说"), emptyList()))
        assertEquals("漫画", editGroups("小说,漫画", emptyList(), listOf("小说")))
        assertEquals("", editGroups("小说", listOf("小说"), listOf("小说")))
    }

    @Test fun editorCoversCapabilityFields() {
        val paths = SourceEditModel.fields.map { it.path }.toSet()
        for (path in listOf("enabled", "coverDecodeJs", "ruleSearch.checkKeyWord",
            "ruleBookInfo.canReName", "ruleBookInfo.downloadUrls", "ruleBookInfo.updateTime",
            "ruleToc.isPay", "ruleContent.title", "ruleContent.imageDecode",
            "ruleContent.subContent", "ruleContent.subRegex",
            "loginUrl", "loginUi", "loginCheckJs", "weight", "respondTime", "customOrder"))
            assertTrue(path, path in paths)
        // Sections stay contiguous after the additions.
        SourceEditModel.tabs.forEach { tab ->
            assertEquals(tab, SourceEditModel.fieldsOf(tab).map { it.path },
                SourceEditModel.sectionsOf(tab).flatMap { it.second }.map { it.path })
        }
        val values = SourceEditModel.extract(
            """{"bookSourceName":"源","bookSourceUrl":"https://e.com","enabled":false,
                "ruleBookInfo":{"canReName":true},"concurrentRate":"fast"}""")
        assertEquals("false", values["enabled"])
        assertEquals("true", values["ruleBookInfo.canReName"])
        assertTrue(SourceEditModel.validate(values).warnings
            .any { "concurrentRate" in it })
    }

    @Test fun loginUiArrayDeclaresLoginAndSortKeysParse() {
        val batch = parseReadingJson(
            """[{"bookSourceName":"源","bookSourceUrl":"https://e.com",
                 "loginUi":[{"name":"账号","type":"text"}],
                 "weight":7,"respondTime":1234,"customOrder":3},
                {"bookSourceName":"无登录源","bookSourceUrl":"https://f.com"}]""")
        assertTrue(batch.rows[0].hasLogin)
        assertEquals(7, batch.rows[0].weight)
        assertEquals(1234, batch.rows[0].respondTimeMs)
        assertEquals(3, batch.rows[0].customOrder)
        assertFalse(batch.rows[1].hasLogin)
        assertNull(batch.rows[1].respondTimeMs)
        assertEquals(0, batch.rows[1].weight)
    }
}
