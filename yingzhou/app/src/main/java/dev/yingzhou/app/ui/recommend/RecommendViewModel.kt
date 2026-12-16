package dev.yingzhou.app.ui.recommend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.recommendation.*
import dev.yingzhou.app.ui.player.SourceSearchCatalog
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

internal data class RecommendState(
    val shelves: List<DiscoverShelf> = emptyList(), val loading: Boolean = false,
    val refreshing: Boolean = false, val error: String = "", val query: String = "",
    // 已提交搜索词：打字只改 query 不搜，点搜索/回车才把 query 记到这里并真正搜索；
    // 货架与搜索结果的显隐以 submittedQuery 为准，打字途中不藏货架、不发请求。
    val submittedQuery: String = "",
    val search: List<DiscoverTitle> = emptyList(), val searching: Boolean = false,
    val searchHasMore: Boolean = false, val searchLoadingMore: Boolean = false,
    val detail: DiscoverDetail? = null, val detailLoading: Boolean = false,
    val selected: DiscoverTitle? = null,
    val playback: List<SourceSearchGroup> = emptyList(), val playbackLoading: Boolean = false,
    val playbackError: String = "", val playbackResult: SourceSearchResult? = null,
    val selectedSeason: DiscoverSeason? = null, val seasonLoading: Boolean = false,
    // 找播放源范围：目前接口/单个站源/自由选接口/自由选站源/全部接口。
    val sourceScope: RecommendSourceScope = RecommendSourceScope.CURRENT_INTERFACE,
    val selectedGroupIds: Set<String> = emptySet(), val selectedSourceIds: Set<String> = emptySet(),
    val singleSourceId: String = "", val quickOnly: Boolean = false,
    val catalog: List<SearchSource> = emptyList(), val catalogLoading: Boolean = false,
    val currentGroupId: String = "", val currentSourceId: String = "",
    val playbackSearched: Int = 0, val playbackTotal: Int = 0,
    val tmdbStyle: TmdbStyle = TmdbStyle.STYLE2,
)

internal class RecommendViewModel(
    private var repository: DiscoverRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(RecommendState())
    val state = _state.asStateFlow()
    private var generation = 0
    private var job: Job? = null
    private var detailJob: Job? = null
    private var seasonJob: Job? = null
    private var searchJob: Job? = null
    private var playbackResolver: SourceSearchResolver? = null
    private var playbackJob: Job? = null
    private var catalogJob: Job? = null
    val prefs = DiscoverPreferences(AppGraph.settings.applicationContext)
    private var currentConfig: DiscoverConfig = prefs.read()

    init {
        val saved = prefs.readSourceScope()
        _state.value = _state.value.copy(
            sourceScope = RecommendSourceScope.entries.firstOrNull { it.name == saved.scope }
                ?: RecommendSourceScope.CURRENT_INTERFACE,
            selectedGroupIds = saved.groupIds, selectedSourceIds = saved.sourceIds,
            singleSourceId = saved.singleSourceId, quickOnly = saved.quickOnly,
            tmdbStyle = currentConfig.style)
    }

    private fun persistScope() {
        val s = _state.value
        prefs.writeSourceScope(DiscoverPreferences.SourceScopeSelection(
            s.sourceScope.name, s.selectedGroupIds, s.selectedSourceIds, s.singleSourceId, s.quickOnly))
    }

    fun setSourceScope(scope: RecommendSourceScope) {
        // 只记范围，不预取目录、不找源；目录等用户点「选择」或「找源播放」时再读。
        _state.value = _state.value.copy(sourceScope = scope); persistScope()
    }
    fun setSelectedGroups(ids: Set<String>) {
        _state.value = _state.value.copy(selectedGroupIds = ids); persistScope()
    }
    fun setSelectedSources(ids: Set<String>) {
        _state.value = _state.value.copy(selectedSourceIds = ids); persistScope()
    }
    fun setSingleSource(id: String) {
        _state.value = _state.value.copy(singleSourceId = id); persistScope()
    }
    fun setQuickOnly(value: Boolean) {
        _state.value = _state.value.copy(quickOnly = value); persistScope()
    }

    /**
     * 接口/站源目录：只在用户主动点「选择」或「找源播放」时读，绝不进页/进详情自动预取。
     * 全量目录拼装放后台线程并限时，主线程只收结果。
     */
    fun loadCatalog(force: Boolean = false) {
        if (!force && (_state.value.catalog.isNotEmpty() || catalogJob?.isActive == true)) return
        catalogJob?.cancel()
        _state.value = _state.value.copy(catalogLoading = true)
        catalogJob = viewModelScope.launch {
            try {
                val captured = withTimeoutOrNull(10_000) {
                    withContext(Dispatchers.Default) {
                        val snap = currentSnapshot()
                        SourceSearchCatalog.capture(snap) to snap
                    }
                }
                if (captured == null) {
                    _state.value = _state.value.copy(catalogLoading = false); return@launch
                }
                val (catalog, snap) = captured
                _state.value = _state.value.copy(catalog = catalog, catalogLoading = false,
                    currentGroupId = snap.site?.groupId ?: "local", currentSourceId = snap.sourceId)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _state.value = _state.value.copy(catalogLoading = false) }
        }
    }

    private suspend fun currentSnapshot(): RecommendationSnapshot {
        val repo = AppGraph.content; repo.awaitReady()
        val site = repo.selectedSite()
        return RecommendationSnapshot(AppGraph.library.currentSourceId(),
            if (repo.activeKind?.name == "PYTHON" && site == null) AppGraph.settings.activeSourcePath else "",
            site?.extend ?: AppGraph.settings.sourceExtend, repo.activeKind?.name ?: "UNSUPPORTED", site)
    }

    fun load(force: Boolean = false) {
        refreshConfigIfChanged()
        val id = ++generation; job?.cancel()
        _state.value = _state.value.copy(loading = !force && _state.value.shelves.isEmpty(), refreshing = force, error = "")
        job = viewModelScope.launch {
            try {
                // 先秒出磁盘缓存，再流式逐榜上屏，不等最慢榜单。
                if (_state.value.shelves.isEmpty()) {
                    val cached = repository.cachedShelves()
                    if (id == generation && cached.isNotEmpty())
                        _state.value = _state.value.copy(shelves = cached, loading = false)
                }
                var rows: List<DiscoverShelf> = _state.value.shelves
                // 榜单抓取/解析（Netflix TSV 可达数 MB）放后台线程，主线程只收累计列表上屏。
                repository.shelvesStream(force).flowOn(Dispatchers.Default).collect { streamed ->
                    if (id != generation) return@collect
                    // 流式累计与已有缓存合并：未回来的榜单保留缓存版，不闪空。
                    val byKey = streamed.associateBy { it.key }
                    val merged = (streamed + rows.filter { it.key !in byKey })
                    rows = merged
                    _state.value = _state.value.copy(shelves = merged, loading = false)
                }
                if (id == generation) _state.value = _state.value.copy(shelves = rows, loading = false, refreshing = false,
                    error = if (rows.none { it.items.isNotEmpty() }) rows.firstNotNullOfOrNull { it.error } ?: "推荐暂不可用" else "")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (id == generation) _state.value = _state.value.copy(loading = false, refreshing = false,
                error = if (_state.value.shelves.none { it.items.isNotEmpty() }) "推荐加载失败" else "") }
        }
    }
    fun open(title: DiscoverTitle) {
        refreshConfigIfChanged()
        // 打开详情只载影视资料：不预取站源目录、不自动找源（旧版 sourceMatch 默认开，
        // 一点卡就全范围扇出搜索，站源多时直接卡死）。找源只等用户点「找源播放」。
        detailJob?.cancel(); seasonJob?.cancel(); playbackJob?.cancel()
        playbackResolver?.close(); playbackResolver = null
        _state.value = _state.value.copy(selected = title, detail = null, detailLoading = true,
            selectedSeason = null, seasonLoading = false, playbackLoading = false,
            playback = emptyList(), playbackError = "", playbackResult = null,
            playbackSearched = 0, playbackTotal = 0)
        detailJob = viewModelScope.launch {
            try {
                val detail = withContext(Dispatchers.Default) { repository.detail(title) }
                if (_state.value.selected?.key == title.key) _state.value = _state.value.copy(detail = detail, detailLoading = false)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (_state.value.selected?.key == title.key) _state.value = _state.value.copy(detailLoading = false,
                    detail = DiscoverDetail(title, error = "影视资料加载失败"))
            }
        }
        // 不自动找源：sourceMatch 旧开关不再触发搜索，找源只由用户点「找源播放」触发。
    }
    fun loadSeason(number: Int) {
        val detail = _state.value.detail ?: return
        val season = detail.seasons.firstOrNull { it.number == number } ?: return
        if (_state.value.selectedSeason?.number == number) {
            seasonJob?.cancel(); _state.value = _state.value.copy(selectedSeason = null, seasonLoading = false); return
        }
        seasonJob?.cancel()
        val detailKey = _state.value.selected?.key ?: return
        _state.value = _state.value.copy(selectedSeason = season.copy(episodeDetails = emptyList()), seasonLoading = true)
        seasonJob = viewModelScope.launch {
            val value = try { withContext(Dispatchers.Default) { repository.season(detail.title, number) } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            if (_state.value.selected?.key == detailKey && _state.value.detail === detail && _state.value.selectedSeason?.number == number)
                _state.value = _state.value.copy(selectedSeason = value ?: season.copy(episodeDetails = emptyList()), seasonLoading = false)
        }
    }
    fun closeDetail() {
        detailJob?.cancel(); seasonJob?.cancel(); playbackJob?.cancel(); playbackResolver?.close(); playbackResolver = null
        _state.value = _state.value.copy(selected = null, detail = null, selectedSeason = null,
            detailLoading = false, seasonLoading = false, playback = emptyList(), playbackLoading = false, playbackError = "")
    }
    // 搜索结果缓存：同词重复搜（改字回退、切页回来）直接命中，不再打网络。
    private val searchCache = object : LinkedHashMap<String, Pair<List<DiscoverTitle>, Boolean>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<List<DiscoverTitle>, Boolean>>?) = size > 32
    }
    private var searchGeneration = 0
    private var searchPage = 0

    /** 打字只更新输入框，绝不搜索、不藏货架；删空则取消在飞搜索并回到货架。 */
    fun onQueryChange(query: String) {
        val raw = query.take(120)
        if (raw.isBlank()) { clearSearch(); return }
        _state.value = _state.value.copy(query = raw)
    }

    fun clearSearch() {
        searchJob?.cancel(); searchGeneration++; searchPage = 0
        _state.value = _state.value.copy(query = "", submittedQuery = "", search = emptyList(),
            searching = false, searchHasMore = false, searchLoadingMore = false)
    }

    /**
     * 主动搜索：只由用户点「搜索」按钮或键盘搜索键触发。
     * 防抖：同词在飞时重复点直接忽略；新提交取消旧任务并短暂合并连点；
     * 限时：远程搜索 15 秒封顶，超时只留本地货架命中，不无限转圈。
     */
    fun submitSearch() {
        val raw = _state.value.query
        val q = discoverQuery(raw)
        if (q.isEmpty()) { clearSearch(); return }
        if (_state.value.searching && _state.value.submittedQuery == raw) return
        searchJob?.cancel()
        val generation = ++searchGeneration
        searchPage = 0
        searchCache[q.lowercase()]?.let { (rows, hasMore) ->
            _state.value = _state.value.copy(submittedQuery = raw, search = rows, searching = false,
                searchHasMore = hasMore, searchLoadingMore = false)
            return
        }
        _state.value = _state.value.copy(submittedQuery = raw, searching = true, searchLoadingMore = false)
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(150) // 防抖：连点/改词重提只发最后一次
            if (generation != searchGeneration) return@launch
            val shelves = _state.value.shelves
            val local = withContext(Dispatchers.Default) {
                shelves.flatMap { it.items }.filter {
                    it.title.contains(q, ignoreCase = true) || it.originalTitle.contains(q, ignoreCase = true)
                }.distinctBy { it.key }
            }
            if (generation != searchGeneration) return@launch
            if (local.isNotEmpty()) _state.value = _state.value.copy(search = local) // 本地先出，不等网络
            val remote = try {
                withTimeoutOrNull(15_000) {
                    withContext(Dispatchers.Default) { repository.searchPage(q, 0) }
                } ?: DiscoverRepository.SearchPage(emptyList(), false)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { DiscoverRepository.SearchPage(emptyList(), false) }
            currentCoroutineContext().ensureActive()
            if (generation != searchGeneration) return@launch
            val rows = (remote.items + local).distinctBy { it.key }
            if (rows.isNotEmpty()) searchCache[q.lowercase()] = rows to remote.hasMore
            _state.value = _state.value.copy(search = rows, searching = false, searchHasMore = remote.hasMore)
        }
    }

    fun loadMoreSearch() {
        val q = discoverQuery(_state.value.submittedQuery)
        if (q.isEmpty() || _state.value.searching || _state.value.searchLoadingMore || !_state.value.searchHasMore) return
        val generation = searchGeneration
        val nextPage = searchPage + 1
        _state.value = _state.value.copy(searchLoadingMore = true)
        searchJob = viewModelScope.launch {
            val remote = try {
                withTimeoutOrNull(15_000) {
                    withContext(Dispatchers.Default) { repository.searchPage(q, nextPage) }
                } ?: DiscoverRepository.SearchPage(emptyList(), false)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { DiscoverRepository.SearchPage(emptyList(), false) }
            currentCoroutineContext().ensureActive()
            if (generation != searchGeneration) return@launch
            searchPage = nextPage
            val rows = (_state.value.search + remote.items).distinctBy { it.key }
            searchCache[q.lowercase()] = rows to remote.hasMore
            _state.value = _state.value.copy(search = rows, searchLoadingMore = false,
                searchHasMore = remote.hasMore && remote.items.isNotEmpty())
        }
    }
    /**
     * 找播放源：只由用户点「找源播放」触发，绝不自动跑。
     * 防卡死：整轮后台线程（主线程只收状态）、并发收紧、单源/单批/整轮三级超时、
     * 结果发布节流且评分只算一次，站源再多也不会把主线程拖死；随时可点「停止找源」取消。
     */
    fun findPlayback(title: DiscoverTitle) {
        val keyword = title.title.trim()
        if (keyword.isEmpty()) return
        // 防抖：同一片正在找源时重复点不重开一轮（按钮此时是「停止找源」）。
        if (_state.value.playbackLoading && _state.value.selected?.key == title.key) return
        playbackJob?.cancel(); playbackResolver?.close()
        val resolver = SourceSearchResolver(sourceTimeoutMs = 6_000, batchTimeoutMs = 12_000, concurrency = 4)
        playbackResolver = resolver
        _state.value = _state.value.copy(selected = title, playbackLoading = true, playback = emptyList(),
            playbackError = "", playbackResult = null, playbackSearched = 0, playbackTotal = 0)
        playbackJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                // 目录此刻才读（用户已主动找源）；当前接口可能已切换，组别以最新快照为准重算。
                val snap = currentSnapshot()
                val catalog = _state.value.catalog.ifEmpty {
                    withTimeoutOrNull(10_000) { SourceSearchCatalog.capture(snap) } ?: emptyList()
                }
                val st = _state.value
                val sources = selectRecommendSources(catalog, snap.site?.groupId ?: "local", snap.sourceId,
                    st.sourceScope, st.selectedGroupIds, st.selectedSourceIds, st.singleSourceId, st.quickOnly)
                _state.value = _state.value.copy(catalog = catalog, playbackTotal = sources.size,
                    currentGroupId = snap.site?.groupId ?: "local", currentSourceId = snap.sourceId)
                if (sources.isEmpty()) {
                    _state.value = _state.value.copy(playbackLoading = false,
                        playbackError = when (st.sourceScope) {
                            RecommendSourceScope.SELECTED_INTERFACES -> "还没勾选接口，点「选择」勾几个接口再找源"
                            RecommendSourceScope.SELECTED_SOURCES -> "还没勾选站源，点「选择」勾几个站源再找源"
                            else -> "当前范围没有可搜索的播放源，请先添加或启用接口，或换个范围"
                        })
                    return@launch
                }
                // 回调来自后台并发线程：结果表与计数统一加锁，发布时取快照排序。
                val groups = linkedMapOf<String, SourceSearchGroup>()
                val bestScore = mutableMapOf<String, Int>()
                var searched = 0
                var lastPublishMs = 0L
                fun publish(force: Boolean = false) {
                    val now = System.currentTimeMillis()
                    val published = synchronized(groups) {
                        if (!force && now - lastPublishMs < 300) null
                        else {
                            lastPublishMs = now
                            // 有命中且匹配度高的组排前面（评分入表时算一次，不再每次发布全量重算）。
                            groups.values.sortedWith(
                                compareByDescending<SourceSearchGroup> { bestScore[it.source.id] ?: -1 }
                                    .thenByDescending { it.items.size }) to searched
                        }
                    } ?: return
                    if (_state.value.selected?.key == title.key)
                        _state.value = _state.value.copy(playback = published.first, playbackSearched = published.second)
                }
                // 整轮预算封顶：范围再大也只搜 60 秒，超时停下并保留已找到的结果。
                val deadlineMs = System.currentTimeMillis() + 60_000
                var timedOut = false
                for (batch in sources.chunked(12)) {
                    currentCoroutineContext().ensureActive()
                    if (System.currentTimeMillis() >= deadlineMs) { timedOut = true; break }
                    resolver.batch(batch, keyword, quick = st.quickOnly) { result ->
                        if (playbackJob?.isActive == true && playbackResolver === resolver) {
                            synchronized(groups) {
                                groups[result.source.id] = result
                                bestScore[result.source.id] =
                                    result.items.maxOfOrNull { discoverTitleScore(title, it.vod) } ?: -1
                                searched++
                            }
                            publish()
                        }
                    }
                    publish(force = true)
                    currentCoroutineContext().ensureActive()
                }
                val best = synchronized(groups) { bestScore.values.maxOrNull() ?: -1 }
                publish(force = true)
                if (_state.value.selected?.key == title.key) _state.value = _state.value.copy(
                    playbackLoading = false,
                    playbackError = when {
                        best > 0 -> ""
                        timedOut -> "找源已达时间上限仍未找到匹配条目，可缩小范围或只勾快速站源再试。"
                        else -> "所选范围未找到匹配条目。可以扩大范围（如全部接口）再试。"
                    })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (_state.value.selected?.key == title.key)
                    _state.value = _state.value.copy(playbackLoading = false, playbackError = "播放源搜索失败，请检查接口后重试")
            }
        }
    }
    fun cancelPlaybackSearch() {
        playbackJob?.cancel(); playbackResolver?.close(); playbackResolver = null
        _state.value = _state.value.copy(playbackLoading = false)
    }
    fun play(result: SourceSearchResult) { _state.value = _state.value.copy(playbackResult = result) }
    fun takePlayback() = _state.value.playbackResult.also { _state.value = _state.value.copy(playbackResult = null) }
    fun config() = prefs.read()

    /** 设置页保存后立即换仓生效（配置已由设置组件落盘，这里只刷新内存仓与样式）。 */
    fun applyConfig(value: DiscoverConfig) {
        job?.cancel(); detailJob?.cancel(); seasonJob?.cancel(); searchJob?.cancel()
        currentConfig = value
        repository = DiscoverRepository(AppGraph.settings.applicationContext, value)
        searchCache.clear(); searchGeneration++
        _state.value = _state.value.copy(query = "", submittedQuery = "", search = emptyList(), searching = false,
            searchHasMore = false, searchLoadingMore = false, tmdbStyle = value.style)
        load(force = true)
    }

    fun saveConfig(value: DiscoverConfig) {
        prefs.write(value)
        applyConfig(prefs.read())
    }

    /** 在设置页改过 TMDB 配置后回到推荐页：发现配置变化就换仓，不用重启 App。 */
    private fun refreshConfigIfChanged() {
        val latest = prefs.read()
        if (latest == currentConfig) return
        currentConfig = latest
        repository = DiscoverRepository(AppGraph.settings.applicationContext, latest)
        searchCache.clear(); searchGeneration++
        _state.value = _state.value.copy(tmdbStyle = latest.style)
    }
    override fun onCleared() { generation++; job?.cancel(); detailJob?.cancel(); seasonJob?.cancel(); searchJob?.cancel(); catalogJob?.cancel(); playbackJob?.cancel(); playbackResolver?.close(); super.onCleared() }
}
