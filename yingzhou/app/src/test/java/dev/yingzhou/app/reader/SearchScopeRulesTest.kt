package dev.yingzhou.app.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchScopeRulesTest {
    private fun info(id: String, groups: String = "", searchable: Boolean = true, enabled: Boolean = true) =
        SearchSourceInfo(id, "源$id", parseSourceGroups(groups), searchable, enabled)

    private val sources = listOf(
        info("a", "小说,精选"), info("b", "小说"), info("c", "漫画"),
        info("d", "小说", searchable = false), info("e", "精选", enabled = false),
    )

    @Test fun parseGroupsSplitsCommaVariants() {
        assertEquals(setOf("小说", "精选", "漫画"), parseSourceGroups("小说，精选;漫画"))
        assertEquals(emptySet<String>(), parseSourceGroups("  "))
    }

    @Test fun allScopeOnlyEnabledSearchable() {
        val resolved = resolveSearchScope(SearchScope.All, sources)
        assertEquals(listOf("a", "b", "c"), resolved.sourceIds)
        assertEquals(3, resolved.matched)
    }

    @Test fun groupsScopeIsUnion() {
        val resolved = resolveSearchScope(SearchScope.Groups(setOf("精选", "漫画")), sources)
        assertEquals(listOf("a", "c"), resolved.sourceIds)
    }

    @Test fun singleScopeOnlyThatSource() {
        assertEquals(listOf("b"), resolveSearchScope(SearchScope.Single("b"), sources).sourceIds)
        assertEquals(emptyList<String>(), resolveSearchScope(SearchScope.Single("d"), sources).sourceIds)
    }

    @Test fun availableGroupsCountUsableOnly() {
        // 同数按名称升序（Unicode 序：漫画 < 精选）。
        assertEquals(listOf("小说" to 2, "漫画" to 1, "精选" to 1), availableSearchGroups(sources))
    }

    @Test fun staleGroupsPrunedAndEmptyFallsBackToAll() {
        assertEquals(SearchScope.Groups(setOf("小说")),
            sanitizeSearchScope(SearchScope.Groups(setOf("小说", "已删组")), sources, catalogReady = true))
        assertEquals(SearchScope.All,
            sanitizeSearchScope(SearchScope.Groups(setOf("已删组")), sources, catalogReady = true))
    }

    @Test fun sanitizeWaitsForCatalog() {
        val scope = SearchScope.Groups(setOf("小说"))
        assertEquals(scope, sanitizeSearchScope(scope, emptyList(), catalogReady = false))
    }

    @Test fun staleSingleFallsBack() {
        assertEquals(SearchScope.All, sanitizeSearchScope(SearchScope.Single("gone"), sources, true))
        assertEquals(SearchScope.Single("a"), sanitizeSearchScope(SearchScope.Single("a"), sources, true))
    }

    @Test fun singleNeverPersisted() {
        assertNull(encodePersistedSearchScope(SearchScope.Single("a")))
        assertEquals(SearchScope.All, decodePersistedSearchScope(encodePersistedSearchScope(SearchScope.All)))
        val groups = SearchScope.Groups(setOf("小说", "精选"))
        assertEquals(groups, decodePersistedSearchScope(encodePersistedSearchScope(groups)))
        assertEquals(SearchScope.All, decodePersistedSearchScope(null))
        assertEquals(SearchScope.All, decodePersistedSearchScope("groups:"))
        assertEquals(SearchScope.All, decodePersistedSearchScope("garbage"))
    }

    @Test fun resolveTruncatesWithMatchedCount() {
        val many = (1..MAX_SEARCH_SOURCES + 5).map { info("s$it") }
        val resolved = resolveSearchScope(SearchScope.All, many)
        assertEquals(MAX_SEARCH_SOURCES, resolved.sourceIds.size)
        assertEquals(MAX_SEARCH_SOURCES + 5, resolved.matched)
        assertTrue(resolved.truncated)
    }

    @Test fun labelShowsCounts() {
        assertTrue(searchScopeLabel(SearchScope.All, sources).contains("3"))
        assertTrue(searchScopeLabel(SearchScope.Single("b"), sources).contains("源b"))
    }
}
