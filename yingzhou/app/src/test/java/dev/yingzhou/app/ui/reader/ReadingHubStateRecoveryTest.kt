package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import org.junit.Assert.assertEquals
import org.junit.Test

class ReadingHubStateRecoveryTest {
    @Test fun menuAndBookListErrorsHaveIndependentLifetimes() {
        val base = ReadingHubState().requestError(menu = true, message = "菜单失败")
            .requestError(menu = false, message = "列表失败")
        assertEquals("菜单失败", base.menuError)
        assertEquals("列表失败", base.listError)
        assertEquals("菜单失败", base.error)
        val listRetry = base.requestError(menu = false)
        assertEquals("菜单失败", listRetry.menuError)
        assertEquals("", listRetry.listError)
        assertEquals("菜单失败", listRetry.error)
        val menuRetry = base.requestError(menu = true)
        assertEquals("", menuRetry.menuError)
        assertEquals("列表失败", menuRetry.listError)
        assertEquals("列表失败", menuRetry.error)
    }

    @Test fun backendValueWinsThenSubmittedThenPreviousAndInitial() {
        assertEquals("backend", readingControlValue("backend", "submitted", "old", listOf("backend", "submitted"), "first"))
        assertEquals("submitted", readingControlValue(null, "submitted", "old", listOf("submitted", "old"), "first"))
        assertEquals("old", readingControlValue(null, "bad", "old", listOf("old"), "first"))
        assertEquals("first", readingControlValue("bad", "bad", null, listOf("first", "second"), "first"))
        assertEquals("custom", readingControlValue(null, "custom", null, emptyList(), "first"))
    }

    @Test fun listRetryDoesNotDependOnHasMoreOrSwitchToMenu() {
        val category = ReadingHubState(category = "cat:1", listError = "列表失败", hasMore = false)
        assertEquals(ReadingHubRetry.LIST, readingHubRetry(category))
        assertEquals(ReadingHubRetry.LIST, readingHubRetry(category.copy(keyword = "book")))
        assertEquals(ReadingHubRetry.MENU, readingHubRetry(category.copy(menuError = "菜单失败")))
        assertEquals(ReadingHubRetry.SOURCES, readingHubRetry(category.copy(catalogError = "源列表失败")))
    }

    @Test fun retryWithoutErrorsUsesCurrentQueryBeforeMenu() {
        assertEquals(ReadingHubRetry.QUERY, readingHubRetry(ReadingHubState(category = "cat:2")))
        assertEquals(ReadingHubRetry.QUERY, readingHubRetry(ReadingHubState(keyword = "x")))
        assertEquals(ReadingHubRetry.SELECTED, readingHubRetry(ReadingHubState(selected = syntheticSource())))
        assertEquals(ReadingHubRetry.SOURCES, readingHubRetry(ReadingHubState()))
    }

    @Test fun invalidInitialSelectValueFallsBackToFirstChoice() {
        assertEquals("a", readingControlValue("stale", "stale", "stale", listOf("a", "b"), "retired"))
        assertEquals("b", readingControlValue(null, null, null, listOf("a", "b"), "b"))
        assertEquals("custom", readingControlValue(null, null, null, emptyList(), "custom"))
        assertEquals("", readingControlValue(null, null, null, listOf("", "b"), "retired"))
    }

    @Test fun invalidCategoryClearsCursorAndBooksButKeepsSourceAndMenuError() {
        val source = syntheticSource()
        val old = ReadingHubState(selected = source, loaded = true, hasLogin = true, ready = true,
            classes = listOf(VodClass("cat:1", "A")), category = "cat:stale", keyword = "old",
            books = listOf(Vod(vodId = "book-1", vodName = "Book")),
            filters = listOf(VodFilter(key = "sort", name = "排序")), selections = mapOf("sort" to "desc"),
            page = 7, hasMore = true, loading = true, loadingMore = true,
            menuError = "菜单失败", listError = "旧列表失败", error = "旧列表失败")
        val cleared = invalidateReadingCategory(old)
        assertEquals("", cleared.category)
        assertEquals("", cleared.keyword)
        assertEquals(0, cleared.page)
        assertEquals(emptyList<Vod>(), cleared.books)
        assertEquals(emptyList<VodFilter>(), cleared.filters)
        assertEquals(emptyMap<String, String>(), cleared.selections)
        assertEquals(false, cleared.hasMore)
        assertEquals(false, cleared.loading)
        assertEquals(false, cleared.loadingMore)
        assertEquals("", cleared.listError)
        assertEquals("菜单失败", cleared.menuError)
        assertEquals("菜单失败", cleared.error)
        assertEquals(source, cleared.selected)
        assertEquals(old.classes, cleared.classes)
        assertEquals(true, cleared.hasLogin)
        assertEquals(true, cleared.ready)
    }

    private fun syntheticSource() = SearchSource(
        snapshot = RecommendationSnapshot("source", "", "", "LEGADO", null),
        name = "Fixture", groupId = "group", groupName = "Group",
    )
}
