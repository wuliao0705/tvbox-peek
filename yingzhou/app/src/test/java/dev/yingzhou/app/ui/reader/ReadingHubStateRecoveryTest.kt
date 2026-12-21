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

    @Test fun clearingSearchRestoresPreviousSourceFiltersAndPage() {
        val source = syntheticSource()
        val discovery = ReadingHubState(selected = source, ready = true, loaded = true,
            category = "cat:1", classes = listOf(VodClass("cat:1", "A")),
            books = listOf(Vod(vodId = "old-book")), page = 4, hasMore = true,
            selections = mapOf("sort" to "new"))
        val searching = discovery.copy(keyword = "keyword", books = listOf(Vod(vodId = "search-book")),
            page = 1, loading = true)
        val restored = requireNotNull(searching.restoreDiscovery(discovery))
        assertEquals("", restored.keyword)
        assertEquals(discovery.books, restored.books)
        assertEquals(4, restored.page)
        assertEquals(discovery.selections, restored.selections)
        assertEquals(true, restored.hasMore)
        assertEquals(false, restored.loading)
    }

    @Test fun searchSnapshotsCannotCrossSourcesOrChangedMenus() {
        val source = syntheticSource()
        val old = ReadingHubState(selected = source, ready = true,
            category = "cat:1", classes = listOf(VodClass("cat:1", "A")))
        assertEquals(null, old.copy(selected = source.copy(snapshot = source.snapshot.copy(sourceId = "other"))).restoreDiscovery(old))
        assertEquals(null, old.copy(classes = listOf(VodClass("cat:1", "B"))).restoreDiscovery(old))
        assertEquals(null, old.copy(category = "cat:2").restoreDiscovery(old))
        assertEquals(null, old.restoreDiscovery(old.copy(keyword = "foreign-search")))
        assertEquals(null, old.restoreDiscovery(null))
    }

    @Test fun cancelledAppendRetainsCursorForAppendRetry() {
        val old = ReadingHubState(selected = syntheticSource(), ready = true, loaded = true,
            category = "cat:1", page = 5, hasMore = true, loadingMore = true,
            books = listOf(Vod(vodId = "old-book")))
        val stopped = old.cancelledRequest(menu = false)
        assertEquals(5, stopped.page)
        assertEquals(old.books, stopped.books)
        assertEquals("已取消加载", stopped.listError)
        assertEquals(ReadingHubRetry.LIST, readingHubRetry(stopped))
        assertEquals(true, stopped.retryAppend())
        assertEquals(false, stopped.loadingMore)
    }

    @Test fun cancelledMenuRetriesMenuAndCatalogueHasSeparateCancellation() {
        val menu = ReadingHubState(loading = true, selected = syntheticSource()).cancelledRequest(menu = true)
        assertEquals("已取消加载", menu.menuError)
        assertEquals(ReadingHubRetry.MENU, readingHubRetry(menu))
        val catalog = ReadingHubState(refreshing = true).cancelledRequest(menu = false)
        assertEquals("读取书源已取消", catalog.catalogError)
        assertEquals(ReadingHubRetry.SOURCES, readingHubRetry(catalog))
    }

    @Test fun failedMenuDoesNotBlockQueryAppendOrChangeRetryTarget() {
        val old = ReadingHubState(selected = syntheticSource(), ready = true, loaded = true,
            category = "cat:3", books = listOf(Vod(vodId = "book")), page = 3, hasMore = true)
        for (start in listOf(old.requestError(true, "菜单失败"), old.copy(loading = true).cancelledRequest(true))) {
            val query = start.copy(keyword = "雨", page = 1).requestError(false)
            assertEquals("", query.error)
            assertEquals(true, query.canAppendDiscovery())
            assertEquals(false, query.copy(loadingMore = true).canAppendDiscovery())
            assertEquals(ReadingHubRetry.QUERY, readingHubRetry(query))
            val failed = query.requestError(false, "下一页超时").copy(catalogError = "书源刷新失败")
            assertEquals("下一页超时", failed.error)
            assertEquals(ReadingHubRetry.LIST, readingHubRetry(failed))
            assertEquals(false, failed.canAppendDiscovery())
            assertEquals(true, failed.retryAppend())
            assertEquals(start.menuError, query.restoreDiscovery(old)?.error)
        }
    }

    @Test fun interruptedMenuRefreshReturnsToExactMultiPageDiscoveryAfterTwoQueries() {
        val base = ReadingHubState(selected = syntheticSource(), ready = true, loaded = true,
            classes = listOf(VodClass("cat:1", "连载")), category = "cat:1",
            books = (1..60).map { Vod(vodId = "book-$it") }, page = 3, hasMore = true,
            filters = listOf(VodFilter(key = "order")), selections = mapOf("order" to "new"))
        val snapshot = readingDiscoverySnapshotForSearch(base, null)
        val pending = base.copy(loading = true)
        val saved = readingDiscoverySnapshotForSearch(pending, snapshot)
        val query = pending.copy(keyword = "雨", books = emptyList(), page = 0)
        val after = query.copy(keyword = "月", books = listOf(Vod(vodId = "hit")), loading = false, page = 1)
        val restored = requireNotNull(after.restoreDiscovery(readingDiscoverySnapshotForSearch(query, saved)))
        assertEquals(base, restored)
        assertEquals(true, restored.canAppendDiscovery())
    }

    @Test fun olderCatalogResponsePreservesNewerQueryOnlyForAnUnchangedSource() {
        val source = syntheticSource()
        val searching = ReadingHubState(selected = source, ready = true, keyword = "月")
        fun keep(next: SearchSource, generation: Long) =
            preserveReadingSelectionAfterCatalogRefresh(searching, next, 3L, generation)
        assertEquals(true, keep(source, 4L))
        assertEquals(false, keep(source, 3L))
        assertEquals(false, keep(source.copy(snapshot = source.snapshot.copy(extend = "changed")), 4L))
        assertEquals(false, keep(source.copy(snapshot = source.snapshot.copy(sourceId = "other")), 4L))
    }

    @Test fun loginCheckFailureAndManualLoginDoNotExposeOriginalExceptions() {
        fun message(stage: String) = readingHubFailureMessage("搜索", false, false, stage, "internal-data", false)
        assertEquals(true, message("login/check_failed").contains("书源规则"))
        assertEquals(true, message("login/login_required").contains("账号入口"))
        assertEquals(false, message("login/check_failed").contains("internal-data"))
        assertEquals(false, message("login/login_required").contains("internal-data"))
    }

    @Test fun searchPaginationToleratesDuplicatePagesButCannotLoopForever() {
        // Growth always continues while the source claims a next page.
        assertEquals(true, readingHasMore(true, 2, growth = 10, stallPages = 0, selectionsUnchanged = true))
        // Duplicate-only pages get bounded retries, then stop.
        assertEquals(true, readingHasMore(true, 2, growth = 0, stallPages = 0, selectionsUnchanged = true))
        assertEquals(true, readingHasMore(true, 3, growth = 0, stallPages = 1, selectionsUnchanged = true))
        assertEquals(false, readingHasMore(true, 4, growth = 0, stallPages = MAX_STALL_PAGES, selectionsUnchanged = true))
        assertEquals(1, nextStallPages(0, 0))
        assertEquals(0, nextStallPages(3, 2))
        // No next page, changed selections, or an exhausted cursor all stop.
        assertEquals(false, readingHasMore(false, 2, growth = 10, stallPages = 0, selectionsUnchanged = true))
        assertEquals(false, readingHasMore(true, 2, growth = 10, stallPages = 0, selectionsUnchanged = false))
        assertEquals(false, readingHasMore(true, Int.MAX_VALUE, growth = 10, stallPages = 0, selectionsUnchanged = true))
    }

    @Test fun errorRowsAreLayeredAndIndependent() {
        val all = ReadingHubState(catalogError = "目录失败", menuError = "菜单失败",
            listError = "书单失败")
        assertEquals(
            listOf(DiscoveryErrorLayer.CATALOG, DiscoveryErrorLayer.MENU, DiscoveryErrorLayer.LIST),
            discoveryErrorRows(all).map { it.layer })
        // 搜索页不展示菜单层行，但菜单错误保留待返回发现。
        val searching = all.copy(keyword = "斗破")
        assertEquals(listOf(DiscoveryErrorLayer.CATALOG, DiscoveryErrorLayer.LIST),
            discoveryErrorRows(searching).map { it.layer })
        assertEquals("菜单失败", searching.menuError)
        assertEquals(emptyList<DiscoveryErrorRow>(), discoveryErrorRows(ReadingHubState()))
        // 只清一层不影响其他层行。
        assertEquals(listOf(DiscoveryErrorLayer.CATALOG, DiscoveryErrorLayer.LIST),
            discoveryErrorRows(all.requestError(menu = true)).map { it.layer })
    }

    @Test fun firstPageStartClearsLoadedBooksUntilSuccessReplaces() {
        val loaded = ReadingHubState(category = "cat:2", page = 3, hasMore = true,
            books = listOf(Vod(vodId = "old-1"), Vod(vodId = "old-2")))
        val start = discoveryPageStart(loaded, append = false)
        // 换分类/筛选/搜索立即清旧书单显加载，避免旧分类书单
        // 在新分类下可点误导；失败空态不留旧。
        assertEquals(emptyList<Vod>(), start.books)
        assertEquals(0, start.page)
        assertEquals(false, start.hasMore)
        assertEquals(true, start.loading)
        // 成功整表替换；追加才合并去重。
        assertEquals(listOf("new-1"),
            discoveryPageBooks(start.books, listOf(Vod(vodId = "new-1"), Vod(vodId = "")), false)
                .map { it.vodId })
        assertEquals(listOf("old-1", "old-2", "new-1"),
            discoveryPageBooks(loaded.books,
                listOf(Vod(vodId = "old-2"), Vod(vodId = "new-1")), true).map { it.vodId })
        val appendStart = discoveryPageStart(loaded, append = true)
        assertEquals(3, appendStart.page)
        assertEquals(true, appendStart.loadingMore)
        assertEquals(loaded.books, appendStart.books)
    }

    @Test fun staleGenerationCannotWriteState() {
        assertEquals(true, discoveryRequestCurrent(5L, 5L))
        assertEquals(false, discoveryRequestCurrent(4L, 5L))
        assertEquals(false, discoveryRequestCurrent(6L, 5L))
    }

    private fun syntheticSource() = SearchSource(
        snapshot = RecommendationSnapshot("source", "", "", "LEGADO", null),
        name = "Fixture", groupId = "group", groupName = "Group",
    )
}
