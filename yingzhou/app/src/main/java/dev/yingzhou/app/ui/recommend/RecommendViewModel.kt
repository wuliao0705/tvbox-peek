package dev.yingzhou.app.ui.recommend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.recommendation.*
import dev.yingzhou.app.ui.player.SourceSearchCatalog
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext

internal data class RecommendState(
    val shelves: List<DiscoverShelf> = emptyList(), val loading: Boolean = false,
    val refreshing: Boolean = false, val error: String = "", val query: String = "",
    val search: List<DiscoverTitle> = emptyList(), val searching: Boolean = false,
    val searchHasMore: Boolean = false, val searchLoadingMore: Boolean = false,
    val detail: DiscoverDetail? = null, val detailLoading: Boolean = false,
    val selected: DiscoverTitle? = null,
    val playback: List<SourceSearchGroup> = emptyList(), val playbackLoading: Boolean = false,
    val playbackError: String = "", val playbackResult: SourceSearchResult? = null,
    val selectedSeason: DiscoverSeason? = null, val seasonLoading: Boolean = false,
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
    val prefs = DiscoverPreferences(AppGraph.settings.applicationContext)
    fun load(force: Boolean = false) {
        val id = ++generation; job?.cancel()
        _state.value = _state.value.copy(loading = !force && _state.value.shelves.isEmpty(), refreshing = force, error = "")
        job = viewModelScope.launch {
            try {
                val rows = repository.shelves(force)
                if (id == generation) _state.value = _state.value.copy(shelves = rows, loading = false, refreshing = false,
                    error = if (rows.none { it.items.isNotEmpty() }) rows.firstNotNullOfOrNull { it.error } ?: "推荐暂不可用" else "")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (id == generation) _state.value = _state.value.copy(loading = false, refreshing = false, error = "推荐加载失败") }
        }
    }
    fun open(title: DiscoverTitle) {
        detailJob?.cancel(); seasonJob?.cancel(); playbackJob?.cancel()
        playbackResolver?.close(); playbackResolver = null
        _state.value = _state.value.copy(selected = title, detail = null, detailLoading = true,
            selectedSeason = null, seasonLoading = false, playbackLoading = false,
            playback = emptyList(), playbackError = "", playbackResult = null)
        detailJob = viewModelScope.launch {
            try {
                val detail = repository.detail(title)
                if (_state.value.selected?.key == title.key) _state.value = _state.value.copy(detail = detail, detailLoading = false)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (_state.value.selected?.key == title.key) _state.value = _state.value.copy(detailLoading = false,
                    detail = DiscoverDetail(title, error = "影视资料加载失败"))
            }
        }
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
            val value = try { repository.season(detail.title, number) }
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

    fun search(query: String) {
        searchJob?.cancel()
        val raw = query.take(120)
        val q = discoverQuery(raw)
        val generation = ++searchGeneration
        searchPage = 0
        if (q.isEmpty()) {
            _state.value = _state.value.copy(query = raw, search = emptyList(), searching = false,
                searchHasMore = false, searchLoadingMore = false)
            return
        }
        searchCache[q.lowercase()]?.let { (rows, hasMore) ->
            _state.value = _state.value.copy(query = raw, search = rows, searching = false,
                searchHasMore = hasMore, searchLoadingMore = false)
            return
        }
        // 不清空旧结果等新结果，避免每敲一字列表闪空、整页重排。
        _state.value = _state.value.copy(query = raw, searching = true, searchLoadingMore = false)
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(250) // 防抖：连打只发最后一次
            val shelves = _state.value.shelves
            val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                shelves.flatMap { it.items }.filter {
                    it.title.contains(q, ignoreCase = true) || it.originalTitle.contains(q, ignoreCase = true)
                }.distinctBy { it.key }
            }
            if (generation != searchGeneration) return@launch
            if (local.isNotEmpty()) _state.value = _state.value.copy(search = local) // 本地先出，不等网络
            val remote = try { repository.searchPage(q, 0) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { DiscoverRepository.SearchPage(emptyList(), false) }
            currentCoroutineContext().ensureActive()
            if (generation != searchGeneration) return@launch
            val rows = (remote.items + local).distinctBy { it.key }
            if (rows.isNotEmpty()) searchCache[q.lowercase()] = rows to remote.hasMore
            _state.value = _state.value.copy(search = rows, searching = false, searchHasMore = remote.hasMore)
        }
    }

    fun loadMoreSearch() {
        val q = discoverQuery(_state.value.query)
        if (q.isEmpty() || _state.value.searching || _state.value.searchLoadingMore || !_state.value.searchHasMore) return
        val generation = searchGeneration
        val nextPage = searchPage + 1
        _state.value = _state.value.copy(searchLoadingMore = true)
        searchJob = viewModelScope.launch {
            val remote = try { repository.searchPage(q, nextPage) }
                catch (e: CancellationException) { throw e }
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
    fun findPlayback(title: DiscoverTitle) {
        val keyword = title.title.trim()
        if (keyword.isEmpty()) return
        playbackJob?.cancel(); playbackResolver?.close()
        val resolver = SourceSearchResolver(sourceTimeoutMs = 9_000, batchTimeoutMs = 25_000)
        playbackResolver = resolver
        _state.value = _state.value.copy(selected = title, playbackLoading = true, playback = emptyList(), playbackError = "", playbackResult = null)
        playbackJob = viewModelScope.launch {
            try {
                val repo = AppGraph.content; repo.awaitReady()
                val site = repo.selectedSite()
                val snap = RecommendationSnapshot(AppGraph.library.currentSourceId(),
                    if (repo.activeKind?.name == "PYTHON" && site == null) AppGraph.settings.activeSourcePath else "",
                    site?.extend ?: AppGraph.settings.sourceExtend, repo.activeKind?.name ?: "UNSUPPORTED", site)
                val captured = SourceSearchCatalog.capture(snap)
                val sources = SourceSearchCatalog.select(captured, snap, PlayerSearchScope.ALL, emptySet(), false)
                    .let(::discoverPlaybackSources)
                if (sources.isEmpty()) {
                    _state.value = _state.value.copy(playbackLoading = false, playbackError = "当前没有可搜索的播放接口，请先添加或启用接口")
                    return@launch
                }
                val groups = linkedMapOf<String, SourceSearchGroup>()
                for (batch in sources.chunked(SourceSearchResolver.BATCH_SIZE)) {
                    currentCoroutineContext().ensureActive()
                    resolver.batch(batch, keyword, quick = false) { result ->
                        if (playbackJob?.isActive == true && playbackResolver === resolver && _state.value.selected?.key == title.key) {
                            groups[result.source.id] = result
                            _state.value = _state.value.copy(playback = groups.values.toList())
                        }
                    }
                    currentCoroutineContext().ensureActive()
                }
                val all = groups.values.flatMap { it.items }
                val best = all.maxByOrNull { discoverTitleScore(title, it.vod) }?.takeIf { discoverTitleScore(title, it.vod) > 0 }
                _state.value = _state.value.copy(playbackLoading = false, playback = groups.values.toList(),
                    playbackError = if (best == null) "未找到匹配条目。可以稍后重试，或在接口管理中启用更多影视源。" else "")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _state.value = _state.value.copy(playbackLoading = false, playbackError = "播放源搜索失败，请检查接口后重试") }
        }
    }
    fun cancelPlaybackSearch() {
        playbackJob?.cancel(); playbackResolver?.close(); playbackResolver = null
        _state.value = _state.value.copy(playbackLoading = false)
    }
    fun play(result: SourceSearchResult) { _state.value = _state.value.copy(playbackResult = result) }
    fun takePlayback() = _state.value.playbackResult.also { _state.value = _state.value.copy(playbackResult = null) }
    fun config() = prefs.read()
    fun saveConfig(value: DiscoverConfig) {
        job?.cancel(); detailJob?.cancel(); seasonJob?.cancel(); searchJob?.cancel()
        prefs.write(value)
        repository = DiscoverRepository(AppGraph.settings.applicationContext, prefs.read())
        searchCache.clear(); searchGeneration++
        _state.value = _state.value.copy(search = emptyList(), searching = false,
            searchHasMore = false, searchLoadingMore = false)
        load(force = true)
    }
    override fun onCleared() { generation++; job?.cancel(); detailJob?.cancel(); seasonJob?.cancel(); searchJob?.cancel(); playbackJob?.cancel(); playbackResolver?.close(); super.onCleared() }
}
