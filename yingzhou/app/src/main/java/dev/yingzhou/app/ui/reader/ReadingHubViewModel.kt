package dev.yingzhou.app.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.reader.ReadingSourceClassifier
import dev.yingzhou.app.reader.ReadingSourceSettings
import dev.yingzhou.app.reader.legado.LegadoStore
import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.reader.legado.BookRules
import dev.yingzhou.app.reader.legado.account.ReadingActions
import dev.yingzhou.app.subscription.TvBoxJson
import dev.yingzhou.app.subscription.AdapterKind
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

data class ReadingHubState(
    val sources: List<SearchSource> = emptyList(), val selected: SearchSource? = null,
    val loaded: Boolean = false, val refreshing: Boolean = false, val catalogError: String = "",
    val classes: List<VodClass> = emptyList(), val category: String = "",
    val filters: List<VodFilter> = emptyList(), val selections: Map<String, String> = emptyMap(),
    val books: List<Vod> = emptyList(), val keyword: String = "", val page: Int = 0,
    val loading: Boolean = false, val loadingMore: Boolean = false, val hasMore: Boolean = false,
    val error: String = "", val ready: Boolean = false,
    val discover: List<DiscoverItem> = emptyList(), val controlValues: Map<String, String> = emptyMap(), val hasLogin: Boolean = false,
    val menuError: String = "", val listError: String = "",
)

/** Menu and book-list failures have independent lifetimes; the visible error follows retry priority. */
internal fun ReadingHubState.requestError(menu: Boolean, message: String = ""): ReadingHubState {
    val menuError = if (menu) message else this.menuError
    val listError = if (menu) this.listError else message
    return copy(menuError = menuError, listError = listError, error = menuError.ifEmpty { listError })
}

internal fun readingControlValue(
    backend: String?, submitted: String?, previous: String?, choices: List<String>, initial: String,
): String {
    val fallback = initial.takeIf { choices.isEmpty() || it in choices } ?: choices.firstOrNull().orEmpty()
    return listOfNotNull(backend, submitted, previous).firstOrNull {
        choices.isEmpty() || it in choices
    } ?: fallback
}

internal fun invalidateReadingCategory(state: ReadingHubState): ReadingHubState = state.copy(
    category = "", keyword = "", page = 0, books = emptyList(), filters = emptyList(), selections = emptyMap(),
    hasMore = false, loading = false, loadingMore = false, error = state.menuError, listError = "",
)

/** IDs are ordinal positions, so never reuse the old index after a menu refresh. */
internal fun restoredReadingCategory(old: ReadingHubState?, widgets: List<DiscoverItem>, classes: List<VodClass>): VodClass? {
    if (old == null || old.category.isBlank()) return null
    val previous = old.classes.firstOrNull { it.typeId == old.category } ?: return null
    val url = old.discover.firstOrNull { it.id == old.category }?.url?.takeIf { it.isNotBlank() } ?: return null
    val ids = widgets.filter { it.url == url }.mapTo(hashSetOf()) { it.id }
    val linked = classes.filter { it.typeId in ids }
    fun sameGroup(item: VodClass) = item.typeName == previous.typeName && item.section == previous.section &&
        item.channel == previous.channel && item.block == previous.block
    return linked.singleOrNull(::sameGroup)
        ?: linked.singleOrNull { it.typeName == previous.typeName }
        ?: linked.singleOrNull()
        ?: classes.singleOrNull { previous.typeName.isNotBlank() && sameGroup(it) }
}

// A first-page load resets the cursor before dispatch. Only a failed append retains a live cursor.
internal fun ReadingHubState.retryAppend() = listError.isNotEmpty() && page in 1 until Int.MAX_VALUE &&
    hasMore && books.isNotEmpty()

internal enum class ReadingHubRetry { SOURCES, MENU, LIST, QUERY, SELECTED, EMPTY }

internal fun readingHubRetry(state: ReadingHubState): ReadingHubRetry = when {
    state.catalogError.isNotEmpty() -> ReadingHubRetry.SOURCES
    state.menuError.isNotEmpty() -> ReadingHubRetry.MENU
    state.listError.isNotEmpty() -> if (state.keyword.isNotEmpty() || state.category.isNotEmpty())
        ReadingHubRetry.LIST else ReadingHubRetry.EMPTY
    state.keyword.isNotEmpty() || state.category.isNotEmpty() -> ReadingHubRetry.QUERY
    state.selected != null -> ReadingHubRetry.SELECTED
    else -> ReadingHubRetry.SOURCES
}

/** Independent of the homepage. Only the current reading source owns a resolver and its cursor. */
class ReadingHubViewModel : ViewModel() {
    private val _state = MutableStateFlow(ReadingHubState())
    val state = _state.asStateFlow()
    private var browser: RecommendationResolver? = null
    private var homeFilters: Map<String, List<VodFilter>> = emptyMap()
    private var job: Job? = null
    private var generation = 0L
    private var catalogJob: Job? = null
    private var catalogGeneration = 0L
    private var preferred: String? = null
    private var settings = ReadingSourceSettings()

    fun configure(settings: ReadingSourceSettings) {
        if (settings == this.settings) return
        this.settings = settings
        refreshSources(preferredSourceId = settings.selectedId.takeIf { it.isNotBlank() })
    }

    private suspend fun catalog() = withContext(Dispatchers.IO) {
        val repo = AppGraph.content
        repo.awaitReady()
        val local = repo.local.state.value
        val files = local.entries.filter {
            ensureActive()
            it.kind == LocalSourceKind.PYTHON &&
                ReadingSourceClassifier.local(it.name, it.path) == ReadingSourceClassifier.Group.NOVEL
        }.map {
            SearchSource(RecommendationSnapshot("py:${it.path}", it.path, it.extString, "PYTHON", null),
                it.name, "local", local.groupName)
        }
        val subscribed = repo.subscriptions.state.value.configs.flatMap { cfg ->
            cfg.sites.filter { it.runtimeSupported &&
                ReadingSourceClassifier.classify(it.name, it.api) == ReadingSourceClassifier.Group.NOVEL
            }.map { site ->
                val kind = when (site.kind) {
                    AdapterKind.REMOTE_PYTHON -> "PYTHON"
                    AdapterKind.CATVOD -> "JAR"
                    AdapterKind.T4 -> "T4"
                    else -> "CMS"
                }
                SearchSource(RecommendationSnapshot(site.id, "", site.extend, kind, site), site.name, cfg.id, cfg.label)
            }
        }
        (files + subscribed + LegadoStore.catalog()).filter { it.id.isNotBlank() }.distinctBy { it.id }
    }

    fun refreshSources(force: Boolean = false, preferredSourceId: String? = null) {
        if (preferredSourceId != null) preferred = preferredSourceId
        val token = ++catalogGeneration
        catalogJob?.cancel()
        _state.value = state.value.copy(refreshing = true, catalogError = "")
        catalogJob = viewModelScope.launch {
            val list = try { withTimeout(30_000) { catalog() } }
            catch (e: Exception) {
                ensureActive()
                if (token == catalogGeneration) _state.value = state.value.copy(loaded = true, refreshing = false,
                    catalogError = if (e is TimeoutCancellationException) "读取书源超时" else "读取书源失败")
                return@launch
            }
            ensureActive()
            if (token != catalogGeneration) return@launch
            val current = state.value.selected
            val enabled = settings.enabledSources(list)
            val next = enabled.firstOrNull { it.id == preferred } ?: enabled.firstOrNull { it.id == current?.id }
                ?: enabled.firstOrNull()
            preferred = null
            _state.value = state.value.copy(sources = list, loaded = true, refreshing = false)
            when {
                next == null -> { clearBrowser(); _state.value = ReadingHubState(sources = list, loaded = true) }
                force || current == null || next.snapshot.copy(pythonPath = next.snapshot.pythonPath.ifBlank {
                    current.snapshot.pythonPath
                }) != current.snapshot -> select(next)
                else -> _state.value = state.value.copy(selected = next.copy(snapshot = current.snapshot))
            }
        }
    }

    private fun request(start: ReadingHubState, label: String, menu: Boolean = false, load: suspend () -> Unit) {
        val token = ++generation
        job?.cancel()
        _state.value = start.requestError(menu)
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try { load() }
            catch (e: Exception) {
                // A resolver's inner timeout cancels its child, not this still-active request.
                ensureActive()
                if (token != generation) return@launch
                val stage = (e as? YingzhouException)?.detail?.takeIf {
                    it.matches(Regex("(menu|list|library|network)/[a-z0-9_]{1,30}"))
                }
                val reason = when {
                    e is TimeoutCancellationException -> "超时"
                    e is CancellationException -> "已取消"
                    stage != null -> "失败 · ${e.message}"
                    start.category.isNotBlank() && start.classes.any {
                        it.typeId == start.category && it.typeName.contains(Regex("我的|个人|账号|登录"))
                    } -> "未完成，请先通过账号入口登录并验证"
                    else -> "失败"
                }
                val message = label + reason
                _state.value = state.value.copy(loading = false, loadingMore = false).requestError(menu, message)
            }
        }
        job?.start()
    }

    fun select(source: SearchSource) {
        if (source.id in settings.disabled) return
        preferred = null
        clearBrowser()
        val old = state.value
        request(ReadingHubState(sources = old.sources, selected = source, loaded = true, loading = true,
            refreshing = old.refreshing, catalogError = old.catalogError,
            hasLogin = old.selected?.id == source.id && old.hasLogin), "书库加载", menu = true) {
            val origin = source.snapshot
            val exact = if (origin.kind == "PYTHON" && origin.pythonPath.isBlank()) {
                val path = withTimeout(30_000) { AppGraph.content.subscriptions.pythonPath(requireNotNull(origin.site)) }
                origin.copy(pythonPath = path)
            } else origin
            currentCoroutineContext().ensureActive()
            val resolver = RecommendationResolver(exact)
            browser = resolver
            _state.value = state.value.copy(selected = state.value.selected?.copy(snapshot = exact), ready = true)
            loadMenu(source, resolver, old)
        }
    }

    /** Re-run the menu script, keeping the last usable menu if it fails. */
    fun refreshMenu() {
        val old = state.value
        val source = old.selected ?: return refreshSources(force = true)
        val resolver = browser ?: return select(source)
        request(old.copy(loading = true, loadingMore = false), "书库加载", menu = true) {
            loadMenu(source, resolver, old)
        }
    }

    private suspend fun loadMenu(source: SearchSource, resolver: RecommendationResolver, old: ReadingHubState) {
        val sameSource = old.selected?.id == source.id
        val hasLogin = if (source.snapshot.kind == "LEGADO") runCatching {
            val row = JSONObject(LegadoStore.read(source.id))
            listOf("loginUrl", "loginUi").any { !row.isNull(it) && row.optString(it).isNotBlank() }
        }.getOrElse { sameSource && old.hasLogin } else false
        currentCoroutineContext().ensureActive()
        // A transient metadata/menu error must not hide a known login entry for this source.
        _state.value = state.value.copy(hasLogin = hasLogin)
        val home = withTimeout(65_000) { resolver.catalogHome() }
        currentCoroutineContext().ensureActive()
        applyMenu(home, old.takeIf { it.selected?.id == source.id })
    }

    private fun applyMenu(home: HomeData, old: ReadingHubState?, values: Map<String, String> = emptyMap()) {
        val widgets = DiscoverItem.parse(home.exploreItems)
        val classes = home.classes.filter { it.typeId.isNotBlank() }.distinctBy { it.typeId }
        val books = home.list.filter { it.vodId.isNotBlank() }.distinctBy { it.vodId }
        val preserved = restoredReadingCategory(old, widgets, classes)
        val target = if (books.isEmpty()) preserved ?: initialDiscoveryCategory(classes) else null
        val controls = widgets.filter { it.type in setOf("select", "toggle", "text", "password") }.associate { item ->
            val backendCurrent = runCatching { JSONObject(item.raw) }.getOrNull()
                ?.takeUnless { it.isNull("currentValue") }?.optString("currentValue")
            item.title to readingControlValue(backendCurrent, values[item.title], old?.controlValues?.get(item.title),
                item.choices.takeIf { item.type == "select" }.orEmpty(), item.initial)
        }
        homeFilters = home.filters
        val rendered = state.value.copy(classes = classes, books = books, discover = widgets,
            controlValues = controls, category = "", keyword = "", page = 0, filters = emptyList(),
            selections = emptyMap(), hasMore = false, loadingMore = false, loading = target != null)
            .requestError(menu = false)
        _state.value = rendered
        if (target != null) {
            val dimensions = homeFilters[target.typeId].orEmpty().discoveryDimensions()
            val retained = if (preserved == null) emptyMap() else dimensions.validSelections(old?.selections.orEmpty())
            loadPage(rendered.copy(category = target.typeId, filters = dimensions, selections = retained))
        }
    }

    /** Only controls from the currently rendered source can dispatch a script. */
    fun discoverAction(item: DiscoverItem, value: String? = null) {
        val old = state.value
        val source = old.selected ?: return
        if (source.snapshot.kind != "LEGADO" || item !in old.discover) return
        if (item.url.isNotBlank() && (item.action.isBlank() || item.type in setOf("", "url"))) {
            category(item.id)
            return
        }
        val values = if (value == null) old.controlValues else old.controlValues + (item.title to value)
        request(old.copy(loading = true, loadingMore = false), "发现设置", menu = true) {
            val data = withTimeout(65_000) { BookRules.explore(source.id, item.action, values) }
            currentCoroutineContext().ensureActive()
            ReadingActions.accept(source.id, data, propagateRefresh = false)
            applyMenu(TvBoxJson.home(data), old, values)
        }
    }

    fun category(id: String) {
        val old = state.value
        if (old.classes.none { it.typeId == id }) {
            // A blank/stale category must not leave the previous category page visible or paginatable.
            generation++
            job?.cancel()
            _state.value = invalidateReadingCategory(old)
            return
        }
        loadPage(old.copy(category = id, keyword = "", selections = emptyMap(),
            filters = homeFilters[id].orEmpty().discoveryDimensions()))
    }

    fun filter(key: String, value: String) {
        val old = state.value
        if (old.keyword.isNotEmpty() || old.category.isBlank()) return
        if (old.filters.none { it.key == key && it.values.any { opt -> opt.value == value } }) return
        val next = if (old.selections[key] == value) old.selections - key else old.selections + (key to value)
        loadPage(old.copy(selections = next))
    }

    fun clearFilters() {
        val old = state.value
        if (old.keyword.isEmpty() && old.category.isNotBlank()) loadPage(old.copy(selections = emptyMap()))
    }

    fun search(keyword: String) {
        val text = keyword.trim().take(200)
        if (text.isEmpty()) return clearSearch()
        val old = state.value
        if (old.selected?.searchable == true) loadPage(old.copy(keyword = text))
    }

    fun clearSearch() {
        val old = state.value
        if (old.keyword.isEmpty()) return
        if (old.category.isNotBlank()) loadPage(old.copy(keyword = "")) else old.selected?.let(::select)
    }

    fun more() {
        val old = state.value
        if (old.hasMore && !old.loading && !old.loadingMore) loadPage(old, append = true)
    }

    private fun loadPage(old: ReadingHubState, append: Boolean = false) {
        val resolver = browser ?: return
        val search = old.keyword.isNotEmpty()
        val number = if (append) old.page + 1 else 1
        val start = if (append) old.copy(loadingMore = true) else old.copy(loading = true,
            loadingMore = false, hasMore = false, page = 0, books = emptyList())
        request(start, if (append) "加载下一页" else if (search) "搜索" else "分类加载") {
            val page = withTimeout(65_000) {
                if (search) resolver.search(old.keyword, number)
                else resolver.catalogCategory(old.category, number, old.selections)
            }
            currentCoroutineContext().ensureActive()
            val books = (start.books + page.list.filter { it.vodId.isNotBlank() }).distinctBy { it.vodId }
            val dimensions = if (search) old.filters else page.filters?.discoveryDimensions() ?: old.filters
            val selections = dimensions.validSelections(old.selections)
            val more = page.hasNext() && page.page >= number && page.page < Int.MAX_VALUE &&
                books.size > start.books.size && selections == old.selections
            _state.value = state.value.copy(books = books, filters = dimensions, selections = selections,
                loading = false, loadingMore = false, page = maxOf(number, page.page), hasMore = more)
        }
    }

    fun retry() {
        val old = state.value
        when (readingHubRetry(old)) {
            ReadingHubRetry.SOURCES -> refreshSources(force = true, preferredSourceId = old.selected?.id)
            ReadingHubRetry.MENU -> refreshMenu()
            ReadingHubRetry.LIST -> loadPage(old, append = old.retryAppend())
            ReadingHubRetry.QUERY -> loadPage(old)
            ReadingHubRetry.SELECTED -> refreshMenu()
            ReadingHubRetry.EMPTY -> Unit
        }
    }

    fun cancelLoading() {
        val old = state.value
        if (old.refreshing) { catalogGeneration++; catalogJob?.cancel() }
        generation++
        job?.cancel()
        _state.value = old.copy(loading = false, loadingMore = false, loaded = true, refreshing = false,
            catalogError = if (old.refreshing) "读取书源已取消" else old.catalogError,
            error = if (old.loading || old.loadingMore) "已取消加载" else old.error)
    }

    fun target(vod: Vod): SourceSearchResult? = state.value.run {
        if (books.none { it === vod }) null else selected?.let { SourceSearchResult(vod, it.snapshot) }
    }

    private fun clearBrowser() {
        generation++
        job?.cancel()
        homeFilters = emptyMap()
        browser?.let { resolver -> CoroutineScope(Dispatchers.IO).launch { runCatching { resolver.close() } } }
        browser = null
    }

    override fun onCleared() {
        catalogGeneration++
        catalogJob?.cancel()
        clearBrowser()
        super.onCleared()
    }
}
