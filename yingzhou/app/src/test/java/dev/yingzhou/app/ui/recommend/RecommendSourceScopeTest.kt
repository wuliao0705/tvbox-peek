package dev.yingzhou.app.ui.recommend

import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendSourceScopeTest {
    private fun source(id: String, group: String, kind: String = "CMS", quick: Boolean = true,
                       name: String = "影视·$id") =
        SearchSource(RecommendationSnapshot(id, "", "", kind, null), name, group, "接口$group",
            searchable = true, quickSearch = quick)

    private val catalog = listOf(
        source("a1", "A"), source("a2", "A", "PYTHON"), source("a3", "A", "JAR", quick = false),
        source("b1", "B"), source("b2", "B", "T4"),
        source("c1", "C", name = "阅读·书站"),
    )

    private fun select(scope: RecommendSourceScope, groups: Set<String> = emptySet(),
                       sources: Set<String> = emptySet(), single: String = "",
                       quickOnly: Boolean = false) =
        selectRecommendSources(catalog, "A", "a2", scope, groups, sources, single, quickOnly)
            .map { it.id }

    @Test fun currentInterfaceOnlySearchesCurrentGroupFastFirst() {
        // 当前站源 a2 第一，其余 CMS 在 JAR 前。
        assertEquals(listOf("a2", "a1", "a3"), select(RecommendSourceScope.CURRENT_INTERFACE))
    }

    @Test fun singleSourcePicksExactlyOne() {
        assertEquals(listOf("b2"), select(RecommendSourceScope.SINGLE_SOURCE, single = "b2"))
        assertEquals(listOf("a2"), select(RecommendSourceScope.SINGLE_SOURCE))
    }

    @Test fun selectedInterfacesAndSourcesAreFreeChoice() {
        assertEquals(setOf("b1", "b2"),
            select(RecommendSourceScope.SELECTED_INTERFACES, groups = setOf("B")).toSet())
        assertEquals(setOf("a1", "b2"),
            select(RecommendSourceScope.SELECTED_SOURCES, sources = setOf("a1", "b2")).toSet())
        assertTrue(select(RecommendSourceScope.SELECTED_INTERFACES).isEmpty())
    }

    @Test fun allInterfacesExcludesNonVideoAndHonoursQuickOnly() {
        assertEquals(setOf("a1", "a2", "a3", "b1", "b2"),
            select(RecommendSourceScope.ALL_INTERFACES).toSet())
        assertEquals(setOf("a1", "a2", "b1", "b2"),
            select(RecommendSourceScope.ALL_INTERFACES, quickOnly = true).toSet())
    }

    @Test fun interfaceSummaryMarksCurrentAndCounts() {
        val rows = recommendInterfaces(catalog, "A")
        assertEquals("A", rows.first().groupId)
        assertTrue(rows.first().isCurrent)
        assertEquals(3, rows.first().sourceCount)
        assertEquals(listOf("A", "B"), rows.map { it.groupId })
    }
}
