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
    /** Consecutive appended pages that added no new books (duplicate-heavy sources). */
    val stallPages: Int = 0,
    val loading: Boolean = false, val loadingMore: Boolean = false, val hasMore: Boolean = false,
    val error: String = "", val ready: Boolean = false,
    val discover: List<DiscoverItem> = emptyList(), val controlValues: Map<String, String> = emptyMap(), val hasLogin: Boolean = false,
    val menuError: String = "", val listError: String = "",
    /** 非 0 表示当前书单是落盘快照恢复的（保存时刻），刷新成功即清零，UI 明示。 */
    val snapshotSavedAt: Long = 0,
    // 发现页诊断事实（书源定义层）：无 exploreUrl/关闭发现/无 ruleExplore 时给明确诊断不白屏。
    val exploreDeclared: Boolean = true, val exploreEnabled: Boolean = true,
    val ruleExploreDeclared: Boolean = true,
)

/** Menu and book-list failures have independent lifetimes; the visible error follows retry priority. */
internal fun ReadingHubState.requestError(menu: Boolean, message: String = ""): ReadingHubState {
    val menuError = if (menu) message else this.menuError
    val listError = if (menu) this.listError else message
    // Menu diagnostics belong to discovery. Keep them for Back without blocking a query.
    val visible = if (keyword.isNotEmpty()) listError else menuError.ifEmpty { listError }
    return copy(menuError = menuError, listError = listError, error = visible)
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

internal fun ReadingHubState.canAppendDiscovery() = hasMore && !loading && !loadingMore && listError.isEmpty()

/**
 * Whether another page may be requested. The echoed page number is not trusted:
 * sources that always report page=1 (or a total) would stop pagination early or
 * skip pages, so the cursor advances by requested page and growth is the signal.
 * A duplicate-only page does not end pagination immediately (later pages may
 * still add books), but [MAX_STALL_PAGES] in a row do, so a source repeating the
 * same page forever cannot loop.
 */
internal const val MAX_STALL_PAGES = 2

internal fun readingHasMore(sourceHasNext: Boolean, requestedPage: Int, growth: Int,
    stallPages: Int, selectionsUnchanged: Boolean): Boolean =
    sourceHasNext && selectionsUnchanged && requestedPage in 1 until Int.MAX_VALUE &&
        (growth > 0 || stallPages < MAX_STALL_PAGES)

internal fun nextStallPages(growth: Int, stallPages: Int): Int =
    if (growth > 0) 0 else stallPages + 1

/** While a menu request is pending, keep the last stable discovery state as the search return point. */
internal fun readingDiscoverySnapshotForSearch(
    current: ReadingHubState, previous: ReadingHubState?,
): ReadingHubState? = when {
    current.keyword.isNotEmpty() -> previous
    !current.ready -> previous
    current.loading -> previous
    else -> current
}

/** Source scripts sometimes throw raw structure errors; translate to a next step. */
internal fun readingStructureDiagnostic(detail: String?): String? {
    val text = detail?.trim().orEmpty()
    if (text.isEmpty()) return null
    val structure = listOf("结构不匹配", "structure mismatch", "not a function", "is not defined",
        "cannot read propert", "undefined is not", "null is not", "unexpected token", "非JSON")
        .any { text.contains(it, ignoreCase = true) }
    if (!structure) return null
    val line = Regex("line\\s*(\\d+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
    return "失败 · 书源返回结构与规则不匹配" + (line?.let { "（脚本第 $it 行）" } ?: "") +
        "，已降级显示可解析内容；可刷新发现菜单、换分类或切换书源"
}

internal fun readingHubFailureMessage(
    label: String, timeout: Boolean, cancelled: Boolean, stage: String?, detail: String?, loginCategory: Boolean,
): String = label + when {
    timeout -> "超时"
    cancelled -> "已取消"
    stage == "login/check_failed" -> "失败 · 登录状态检查出错，请检查书源规则或登录设置"
    stage == "login/login_required" -> "未完成，请在当前书源的账号入口登录后重试"
    readingStructureDiagnostic(detail) != null -> readingStructureDiagnostic(detail)!!
    stage != null -> "失败 · ${detail?.takeIf { it.isNotBlank() } ?: "书源请求未完成"}"
    loginCategory -> "未完成，请先通过账号入口登录并验证"
    else -> "失败"
}

/** A delayed catalog refresh must not reselect an unchanged source over newer list work. */
internal fun preserveReadingSelectionAfterCatalogRefresh(
    current: ReadingHubState, next: SearchSource, generationAtStart: Long, generationNow: Long,
): Boolean {
    if (generationAtStart == generationNow) return false
    val selected = current.selected ?: return false
    if (selected.id != next.id) return false
    val candidate = next.snapshot.copy(pythonPath = next.snapshot.pythonPath.ifBlank {
        selected.snapshot.pythonPath
    })
    return candidate == selected.snapshot
}

/** Restore only a still-current source and its unchanged discovery menu; foreign snapshots never cross over. */
internal fun ReadingHubState.restoreDiscovery(saved: ReadingHubState?): ReadingHubState? {
    if (saved == null || !saved.ready || saved.keyword.isNotEmpty()) return null
    if (selected?.id != saved.selected?.id || selected?.snapshot != saved.selected?.snapshot) return null
    if (classes != saved.classes || discover != saved.discover || category != saved.category) return null
    return saved.copy(sources = sources, selected = selected, loaded = loaded,
        refreshing = refreshing, catalogError = catalogError, hasLogin = hasLogin,
        controlValues = controlValues, loading = false, loadingMore = false)
        .requestError(menu = true, message = menuError)
}

internal fun ReadingHubState.cancelledRequest(menu: Boolean): ReadingHubState {
    val stopped = copy(loading = false, loadingMore = false, loaded = true, refreshing = false,
        catalogError = if (refreshing) "读取书源已取消" else catalogError)
    return if (loading || loadingMore) stopped.requestError(menu, "已取消加载") else stopped
}

/** 发现分层错误：书源目录层 / 分类菜单层 / 书单层各自一行、各自重试，互不覆盖。 */
internal enum class DiscoveryErrorLayer { CATALOG, MENU, LIST }

internal data class DiscoveryErrorRow(val layer: DiscoveryErrorLayer, val message: String)

/** 当前应展示的错误行（层序固定：目录、菜单、书单）；无错误层不出行。 */
internal fun discoveryErrorRows(state: ReadingHubState): List<DiscoveryErrorRow> = buildList {
    if (state.catalogError.isNotBlank()) add(DiscoveryErrorRow(DiscoveryErrorLayer.CATALOG, state.catalogError))
    // 搜索结果页不展示菜单层错误行（菜单错误保留，返回发现时再显示），与 requestError 可见口径一致。
    if (state.keyword.isEmpty() && state.menuError.isNotBlank())
        add(DiscoveryErrorRow(DiscoveryErrorLayer.MENU, state.menuError))
    if (state.listError.isNotBlank()) add(DiscoveryErrorRow(DiscoveryErrorLayer.LIST, state.listError))
}

/** 书单请求起始状态：换分类/筛选/搜索立即清旧书单显加载，失败空态不留旧；追加保留。 */
internal fun discoveryPageStart(state: ReadingHubState, append: Boolean): ReadingHubState =
    if (append) state.copy(loadingMore = true)
    else state.copy(books = emptyList(), snapshotSavedAt = 0, loading = true, loadingMore = false, hasMore = false, page = 0, stallPages = 0)

/** 书单成功落表：追加合并去重；首屏整表替换（不与保留的旧书单混排）。 */
internal fun discoveryPageBooks(current: List<Vod>, page: List<Vod>, append: Boolean): List<Vod> {
    val fresh = page.filter { it.vodId.isNotBlank() }
    return (if (append) current + fresh else fresh).distinctBy { it.vodId }
}

/** 请求代次守卫：只有最新一代请求可以写状态，旧响应不得覆盖新分类/新搜索。 */
internal fun discoveryRequestCurrent(requestGeneration: Long, currentGeneration: Long): Boolean =
    requestGeneration == currentGeneration

internal enum class ReadingHubRetry { SOURCES, MENU, LIST, QUERY, SELECTED, EMPTY }

internal fun readingHubRetry(state: ReadingHubState): ReadingHubRetry = when {
    state.keyword.isNotEmpty() && state.listError.isNotEmpty() -> ReadingHubRetry.LIST
    state.keyword.isNotEmpty() -> ReadingHubRetry.QUERY
    state.catalogError.isNotEmpty() -> ReadingHubRetry.SOURCES
    state.menuError.isNotEmpty() -> ReadingHubRetry.MENU
    state.listError.isNotEmpty() -> if (state.category.isNotEmpty()) ReadingHubRetry.LIST else ReadingHubRetry.EMPTY
    state.category.isNotEmpty() -> ReadingHubRetry.QUERY
    state.selected != null -> ReadingHubRetry.SELECTED
    else -> ReadingHubRetry.SOURCES
}

/** Independent of the homepage. Only the current reading source owns a resolver and its cursor. */
class ReadingHubViewModel : ViewModel() {
    private val _state = MutableStateFlow(ReadingHubState())
    val state = _state.asStateFlow()
    private var browser: RecommendationResolver? = null
    private var beforeSearch: ReadingHubState? = null
    private var menuRequest = false
    private var homeFilters: Map<String, List<VodFilter>> = emptyMap()
    private var job: Job? = null
    private var generation = 0L
    private var catalogJob: Job? = null
    private var catalogGeneration = 0L
    private var preferred: String? = null
    private var settings = ReadingSourceSettings()

    /** 发现书单快照（进程死亡/断网先显上次书单）；AppGraph 未初始化时静默无快照。 */
    private val snapshotCache: dev.yingzhou.app.reader.DiscoverySnapshotCache? by lazy {
        runCatching {
            dev.yingzhou.app.reader.DiscoverySnapshotCache(
                java.io.File(AppGraph.cacheDir, "discovery_snapshot"))
        }.getOrNull()
    }

    private fun saveSnapshot(sourceId: String, category: String,
        selections: Map<String, String>, page: Int, books: List<Vod>) {
        if (books.isEmpty()) return
        val cache = snapshotCache ?: return
        viewModelScope.launch(Dispatchers.IO) {
            cache.write(dev.yingzhou.app.reader.DiscoverySnapshotCache.Snapshot(
                sourceId, category, selections, page, books, System.currentTimeMillis()))
        }
    }

    private var configured = false
    fun configure(settings: ReadingSourceSettings) {
        if (settings == this.settings && configured) return
        val catalogChanged = !configured || settings.disabled != this.settings.disabled ||
            settings.order != this.settings.order
        this.settings = settings
        configured = true
        // selectedId-only change is the echo of the user's own source pick
        // (chooseSource already called select()); refreshing here re-ran the
        // catalog and re-selected the same source, queueing a second menu
        // load behind the first on the per-source gate.
        if (catalogChanged)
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
        val requestGeneration = generation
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
            // 22轮24：Legado 档案损坏时 catalog() 只回其余源，损坏原因
            // 进 catalogError 横幅明说，不冒充书源整批没导入。
            val legadoCorruption = LegadoStore.corruption.value.orEmpty()
            _state.value = state.value.copy(sources = list, loaded = true,
                refreshing = false, catalogError = legadoCorruption)
            when {
                next == null -> { clearBrowser(); _state.value = ReadingHubState(
                    sources = list, loaded = true, catalogError = legadoCorruption) }
                preserveReadingSelectionAfterCatalogRefresh(state.value, next, requestGeneration, generation) -> {
                    val latestSnapshot = requireNotNull(state.value.selected).snapshot
                    _state.value = state.value.copy(selected = next.copy(snapshot = latestSnapshot))
                }
                force || current == null || next.snapshot.copy(pythonPath = next.snapshot.pythonPath.ifBlank {
                    current.snapshot.pythonPath
                }) != current.snapshot -> select(next)
                else -> _state.value = state.value.copy(selected = next.copy(snapshot = current.snapshot))
            }
        }
    }

    private fun request(start: ReadingHubState, label: String, menu: Boolean = false,
        load: suspend (Long) -> Unit) {
        val token = ++generation
        job?.cancel()
        menuRequest = menu
        _state.value = start.requestError(menu)
        job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try { load(token) }
            catch (e: Exception) {
                // A resolver's inner timeout cancels its child, not this still-active request.
                ensureActive()
                if (!discoveryRequestCurrent(token, generation)) return@launch
                val stage = (e as? YingzhouException)?.detail?.takeIf {
                    it.matches(Regex("(menu|list|library|network|login)/[a-z0-9_]{1,30}"))
                }
                val message = readingHubFailureMessage(label,
                    timeout = e is TimeoutCancellationException,
                    cancelled = e is CancellationException,
                    stage = stage,
                    detail = e.message,
                    loginCategory = start.category.isNotBlank() && start.classes.any {
                        it.typeId == start.category && it.typeName.contains(Regex("我的|个人|账号|登录"))
                    })
                _state.value = state.value.copy(loading = false, loadingMore = false).requestError(menu, message)
            }
        }
        job?.start()
    }

    fun select(source: SearchSource) {
        if (source.id in settings.disabled) return
        beforeSearch = null
        preferred = null
        clearBrowser()
        val old = state.value
        request(ReadingHubState(sources = old.sources, selected = source, loaded = true, loading = true,
            refreshing = old.refreshing, catalogError = old.catalogError,
            hasLogin = old.selected?.id == source.id && old.hasLogin), "书库加载", menu = true) { token ->
            val origin = source.snapshot
            val exact = if (origin.kind == "PYTHON" && origin.pythonPath.isBlank()) {
                val path = withTimeout(30_000) { AppGraph.content.subscriptions.pythonPath(requireNotNull(origin.site)) }
                origin.copy(pythonPath = path)
            } else origin
            currentCoroutineContext().ensureActive()
            if (discoveryRequestCurrent(token, generation)) {
                val resolver = RecommendationResolver(exact)
                browser = resolver
                _state.value = state.value.copy(selected = state.value.selected?.copy(snapshot = exact), ready = true)
                loadMenu(source, resolver, old, token)
            }
        }
    }

    /** Re-run the menu script, keeping the last usable menu if it fails. */
    fun refreshMenu() {
        val old = state.value
        beforeSearch = readingDiscoverySnapshotForSearch(old, beforeSearch)
        val source = old.selected ?: return refreshSources(force = true)
        val resolver = browser ?: return select(source)
        request(old.copy(loading = true, loadingMore = false), "书库加载", menu = true) { token ->
            loadMenu(source, resolver, old, token)
        }
    }

    private suspend fun loadMenu(source: SearchSource, resolver: RecommendationResolver,
        old: ReadingHubState, token: Long) {
        val sameSource = old.selected?.id == source.id
        var exploreDeclared = true
        var exploreEnabled = true
        var ruleExploreDeclared = true
        val hasLogin = if (source.snapshot.kind == "LEGADO") runCatching {
            val row = JSONObject(LegadoStore.read(source.id))
            exploreDeclared = !row.isNull("exploreUrl") && row.optString("exploreUrl").isNotBlank()
            exploreEnabled = row.optBoolean("enabledExplore", true)
            ruleExploreDeclared = row.optJSONObject("ruleExplore") != null
            // 登录入口：loginUrl/loginUi/loginCheckJs 任一声明（五形态分类见 LoginFormRules）。
            listOf("loginUrl", "loginUi", "loginCheckJs")
                .any { !row.isNull(it) && row.optString(it).isNotBlank() }
        }.getOrElse { sameSource && old.hasLogin } else false
        currentCoroutineContext().ensureActive()
        if (!discoveryRequestCurrent(token, generation)) return
        // A transient metadata/menu error must not hide a known login entry for this source.
        _state.value = state.value.copy(hasLogin = hasLogin, exploreDeclared = exploreDeclared,
            exploreEnabled = exploreEnabled, ruleExploreDeclared = ruleExploreDeclared)
        val home = withTimeout(65_000) { resolver.catalogHome() }
        currentCoroutineContext().ensureActive()
        if (!discoveryRequestCurrent(token, generation)) return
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
        val dimensions = target?.let { homeFilters[it.typeId].orEmpty().discoveryDimensions() }
        val retained = if (preserved == null || dimensions == null) emptyMap()
            else dimensions.validSelections(old?.selections.orEmpty())
        // 菜单已更新但分类书单还在加载：保留同源已加载书单，书单失败时不白屏，
        // 成功时由 loadPage 整表替换（discoveryPageBooks 首屏不混排）。
        // 进程重启无内存书单时退到落盘快照先显，刷新成功覆盖、失败保留明示。
        val snapshot = if (books.isEmpty() && old?.books.isNullOrEmpty())
            snapshotCache?.read(state.value.selected?.id.orEmpty(),
                target?.typeId.orEmpty(), retained) else null
        val shownBooks = when {
            target != null && old != null && old.books.isNotEmpty() -> old.books
            books.isNotEmpty() -> books
            snapshot != null -> snapshot.books
            target != null && old != null -> old.books
            else -> books
        }
        val rendered = state.value.copy(classes = classes, books = shownBooks, discover = widgets,
            controlValues = controls, category = "", keyword = "", page = 0, filters = emptyList(),
            selections = emptyMap(), hasMore = false, loadingMore = false, loading = target != null,
            snapshotSavedAt = if (shownBooks === snapshot?.books) snapshot.savedAtMs else 0)
            .requestError(menu = false)
        _state.value = rendered
        if (target == null && books.isNotEmpty()) {
            saveSnapshot(state.value.selected?.id.orEmpty(), "", emptyMap(), 1, books)
        }
        if (target != null && dimensions != null) {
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
        request(old.copy(loading = true, loadingMore = false), "发现设置", menu = true) { token ->
            val data = withTimeout(65_000) { BookRules.explore(source.id, item.action, values) }
            currentCoroutineContext().ensureActive()
            if (discoveryRequestCurrent(token, generation)) {
                ReadingActions.accept(source.id, data, propagateRefresh = false)
                applyMenu(TvBoxJson.home(data), old, values)
            }
        }
    }

    fun category(id: String) {
        beforeSearch = null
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

    fun clearFilters() {
        val old = state.value
        if (old.keyword.isEmpty() && old.category.isNotBlank() && old.selections.isNotEmpty())
            loadPage(old.copy(selections = emptyMap()))
    }

    fun filter(key: String, value: String) {
        val old = state.value
        if (old.keyword.isNotEmpty() || old.category.isBlank()) return
        if (old.filters.none { it.key == key && it.values.any { opt -> opt.value == value } }) return
        val next = if (old.selections[key] == value) old.selections - key else old.selections + (key to value)
        loadPage(old.copy(selections = next))
    }

    fun more() {
        val old = state.value
        if (old.canAppendDiscovery()) loadPage(old, append = true)
    }

    /** Returns true only when the search was accepted and dispatched. A newer
     *  search cancels the previous request (generation-guarded in [request]),
     *  so rapid resubmits cannot interleave pages from two keywords. */
    fun search(keyword: String): Boolean {
        val text = keyword.trim().take(200)
        val old = state.value
        if (text.isEmpty() || old.selected?.searchable != true || !old.ready) return false
        if (old.keyword == text && old.loading) return false
        if (old.keyword.isEmpty()) beforeSearch = readingDiscoverySnapshotForSearch(old, beforeSearch)
        loadPage(old.copy(keyword = text))
        return true
    }

    fun clearSearch() {
        val old = state.value
        if (old.keyword.isEmpty()) return
        val restored = old.restoreDiscovery(beforeSearch)
        beforeSearch = null
        if (restored != null) {
            generation++
            job?.cancel()
            _state.value = restored
        } else if (old.category.isNotBlank()) loadPage(old.copy(keyword = ""))
        else old.selected?.let(::select)
    }

    private fun loadPage(old: ReadingHubState, append: Boolean = false) {
        val resolver = browser ?: return
        val search = old.keyword.isNotEmpty()
        val number = if (append) old.page + 1 else 1
        val start = discoveryPageStart(old, append)
        request(start, if (append) "加载下一页" else if (search) "搜索" else "分类加载") { token ->
            val page = withTimeout(65_000) {
                if (search) resolver.search(old.keyword, number)
                else resolver.catalogCategory(old.category, number, old.selections)
            }
            currentCoroutineContext().ensureActive()
            if (discoveryRequestCurrent(token, generation)) {
                val books = discoveryPageBooks(start.books, page.list, append)
                val dimensions = if (search) old.filters else page.filters?.discoveryDimensions() ?: old.filters
                val selections = dimensions.validSelections(old.selections)
                val growth = if (append) books.size - start.books.size else books.size
                val stallBefore = if (append) old.stallPages else 0
                val hasMore = readingHasMore(page.hasNext(number), number, growth, stallBefore,
                    selections == old.selections)
                // Cursor is the requested page, never the source-echoed one.
                _state.value = state.value.copy(books = books, filters = dimensions, selections = selections,
                    loading = false, loadingMore = false, page = number, hasMore = hasMore,
                    stallPages = nextStallPages(growth, stallBefore), snapshotSavedAt = 0)
                // 发现书单落盘快照：下次进程重启/断网先显这份再刷新。
                if (!search) saveSnapshot(old.selected?.id.orEmpty(), old.category,
                    selections, number, books)
            }
        }
    }

    /** 分层独立重试：目录层 / 菜单层 / 书单层各重试各的，不牵连其他层已加载内容。 */
    fun retryCatalog() = refreshSources(force = true, preferredSourceId = state.value.selected?.id)

    fun retryMenu() = refreshMenu()

    fun retryList() {
        val old = state.value
        if (old.keyword.isNotEmpty() || old.category.isNotBlank())
            loadPage(old, append = old.retryAppend())
        else refreshMenu()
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
        _state.value = old.cancelledRequest(menuRequest)
    }

    fun target(vod: Vod): SourceSearchResult? = state.value.run {
        if (books.none { it === vod }) null else selected?.let { SourceSearchResult(vod, it.snapshot) }
    }

    private fun clearBrowser() {
        beforeSearch = null
        menuRequest = false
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
