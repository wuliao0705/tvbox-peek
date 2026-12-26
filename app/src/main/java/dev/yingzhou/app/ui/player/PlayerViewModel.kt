package dev.yingzhou.app.ui.player

// 作者：无聊
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.player.PlaybackService
import dev.yingzhou.app.player.PlaybackSource
import dev.yingzhou.app.player.PlaybackNavigation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Raw episode tokens, generation-safe resolution and episode-bound resume. */
class PlayerViewModel : ViewModel() {
    private val repo = AppGraph.content
    private val library = AppGraph.library
    // 线路D：取址健康落库，起播择优/自愈换线读它（首帧成败未接此表）。
    private val lineHealth by lazy {
        dev.yingzhou.app.data.LineHealthStore(AppGraph.settings.applicationContext)
    }

    private fun healthMap(sourceId: String, groups: List<PlayGroup>) =
        runCatching { lineHealth.healthFor(sourceId, groups) }.getOrDefault(emptyMap())

    private fun recordLine(sourceId: String, groups: List<PlayGroup>, groupIndex: Int, success: Boolean) {
        val name = groups.getOrNull(groupIndex)?.name ?: return
        runCatching {
            if (success) lineHealth.recordSuccess(sourceId, name)
            else lineHealth.recordFailure(sourceId, name)
        }
    }
    private val _state = MutableStateFlow<LoadState<Resolved>>(LoadState.Idle)
    val state: StateFlow<LoadState<Resolved>> = _state.asStateFlow()
    private val _vod = MutableStateFlow<Vod?>(null)
    val vod: StateFlow<Vod?> = _vod.asStateFlow()
    private val _groups = MutableStateFlow<List<PlayGroup>>(emptyList())
    val groups: StateFlow<List<PlayGroup>> = _groups.asStateFlow()
    private val _groupIndex = MutableStateFlow(0)
    val groupIndex: StateFlow<Int> = _groupIndex.asStateFlow()
    private val _episodeIndex = MutableStateFlow(0)
    val episodeIndex: StateFlow<Int> = _episodeIndex.asStateFlow()
    /** 加载前界面阶段（取详情/解析/换线）；缓冲阶段由播放页按播放器状态推导。 */
    private val _loadStage = MutableStateFlow<PlaybackLoadStage?>(null)
    val loadStage: StateFlow<PlaybackLoadStage?> = _loadStage.asStateFlow()
    private var generation = 0L
    private var resolveJob: Job? = null
    private var prefetchJob: Job? = null
    private data class EpisodeRequest(
        val origin: RecommendationSnapshot, val identity: dev.yingzhou.app.player.PlaybackIdentity, val flag: String,
    )
    private var resolvingSelection: EpisodeRequest? = null
    private var resolvingGeneration = -1L
    private var loadedSourceId = ""
    private var prepared: Resolved? = null
    private var sourceExtend = ""
    private var pendingKey = ""
    private var pythonPath = ""
    private var site: dev.yingzhou.app.subscription.SubscriptionSite? = null
    private var sourceKind = "CMS"
    private var recommendationAnchor: PlaybackItem? = null
    private var recommendationResolver: RecommendationResolver? = null
    private var recommendationJob: Job? = null
    private var recommendationGeneration = 0L
    private val cleanupScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val _recommendations = MutableStateFlow(PlayerRecommendations())
    val recommendations: StateFlow<PlayerRecommendations> = _recommendations.asStateFlow()
    private val _isFavorite = MutableStateFlow(false)
    val isFavorite: StateFlow<Boolean> = _isFavorite.asStateFlow()
    private val _recommendationOpening = MutableStateFlow(false)
    val recommendationOpening: StateFlow<Boolean> = _recommendationOpening.asStateFlow()

    private val _search = MutableStateFlow(PlayerSearchState())
    val search: StateFlow<PlayerSearchState> = _search.asStateFlow()
    private var searchResolver = SourceSearchResolver()
    private var searchJob: Job? = null
    private var catalogJob: Job? = null
    private var searchGeneration = 0L
    private val searchPublishLock = Any()
    private var searchQueue: List<SearchSource> = emptyList()
    private var searchQuick = false
    // 同词同范围重复搜直接命中上次完整结果（重试按钮走 force 绕过）。
    private val searchCache = object : LinkedHashMap<String, List<SourceSearchGroup>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SourceSearchGroup>>?) = size > 16
    }
    private var searchCacheKey = ""

    private var paneJob: Job? = null

    private fun bindPane(item: PlaybackItem) {
        recommendationAnchor = item
        _isFavorite.value = library.isFavorite(item.sourceId, item.vodId)
        val snapshot = RecommendationSnapshot.from(item)
        if (recommendationResolver?.snapshot == snapshot) return
        recommendationGeneration++
        recommendationJob?.cancel()
        recommendationResolver?.let { old -> cleanupScope.launch { old.close() } }
        recommendationResolver = RecommendationResolver(snapshot).also { it.prefer(item.vod.typeName) }
        // 首帧让路：bindPane 在 accept 后立刻触发，旧版当场拉推荐
        // （首页+分类多请求）与搜索目录，与首分片抢带宽/CPU。
        // 延后 4 秒再拉（与下一集预载延后同口径）；期间面板显
        // 加载态，用户手动重试/刷新仍即时。切集换片取消旧延后。
        _recommendations.value = PlayerRecommendations(loading = true)
        cancelSearch()
        _search.value = PlayerSearchState()
        paneJob?.cancel()
        paneJob = viewModelScope.launch {
            kotlinx.coroutines.delay(4_000L)
            if (recommendationResolver?.snapshot == snapshot) {
                // 延后期间用户已手动重试/刷新则不重复拉。
                val rec = _recommendations.value
                if (rec.loading && rec.items.isEmpty() && rec.error == null &&
                    recommendationJob?.isActive != true) retryRecommendations()
                if (_search.value.sources.isEmpty() && catalogJob?.isActive != true)
                    refreshSearchSources()
            }
        }
    }

    fun retryRecommendations() {
        val resolver = recommendationResolver ?: return
        recommendationJob?.cancel()
        val request = ++recommendationGeneration
        _recommendations.value = _recommendations.value.copy(loading = true, error = null)
        recommendationJob = viewModelScope.launch {
            try {
                val items = resolver.load(force = true)
                if (request == recommendationGeneration) _recommendations.value = resolver.pageState.copy(items = items)
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                if (request == recommendationGeneration) _recommendations.value = _recommendations.value.copy(loading = false, error = "推荐加载超时，请重试")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (request == recommendationGeneration) _recommendations.value = _recommendations.value.copy(loading = false, error = "无法加载当前播放源的推荐，请重试")
            }
        }
    }

    fun loadMoreRecommendations() {
        val resolver = recommendationResolver ?: return
        if (_recommendations.value.loading || _recommendations.value.loadingMore || !_recommendations.value.hasMore) return
        val request = ++recommendationGeneration
        _recommendations.value = _recommendations.value.copy(loadingMore = true, error = null)
        recommendationJob = viewModelScope.launch {
            try {
                val page = resolver.loadMore()
                if (request == recommendationGeneration) _recommendations.value = page
            } catch (e: CancellationException) {
                if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                if (request == recommendationGeneration) _recommendations.value = _recommendations.value.copy(loadingMore = false, error = "加载更多超时，可重试")
            } catch (_: Exception) {
                if (request == recommendationGeneration) _recommendations.value = _recommendations.value.copy(loadingMore = false, error = "加载更多失败，可重试")
            }
        }
    }

    fun refreshSearchSources() {
        val snapshot = recommendationAnchor?.let(RecommendationSnapshot::from) ?: return
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            try {
                val sources = SourceSearchCatalog.capture(snapshot)
                if (recommendationAnchor?.let(RecommendationSnapshot::from) == snapshot)
                    _search.value = _search.value.copy(sources = sources, error = null)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _search.value = _search.value.copy(error = "来源目录加载失败，请刷新") }
        }
    }

    fun cancelSearch() {
        searchGeneration++
        searchJob?.cancel()
        searchJob = null
        searchResolver.close()
        searchResolver = SourceSearchResolver()
        _search.value = _search.value.copy(loading = false, cancelled = true,
            groups = _search.value.groups.map { if (it.loading) it.copy(loading = false, error = "已取消，可重试") else it })
    }

    fun searchSources(keyword: String, scope: PlayerSearchScope, selected: Set<String> = emptySet(),
                      quick: Boolean = false, force: Boolean = false) {
        cancelSearch()
        val current = recommendationAnchor?.let(RecommendationSnapshot::from) ?: return
        val text = keyword.trim().take(200)
        if (text.isBlank()) { _search.value = _search.value.copy(error = "请输入搜索关键词"); return }
        searchQueue = SourceSearchCatalog.select(_search.value.sources, current, scope, selected, quick)
        searchQuick = quick
        searchCacheKey = listOf(text.lowercase(), scope.name, quick.toString(),
            selected.sorted().joinToString(","), searchQueue.joinToString(",") { it.id }.hashCode().toString())
            .joinToString("|")
        if (!force) searchCache[searchCacheKey]?.let { cached ->
            searchQueue = emptyList()
            _search.value = PlayerSearchState(sources = _search.value.sources, groups = cached,
                keyword = text, scope = scope, searched = cached.size, total = cached.size)
            return
        }
        _search.value = PlayerSearchState(sources = _search.value.sources, keyword = text, scope = scope,
            total = searchQueue.size, hasMoreSources = searchQueue.isNotEmpty(),
            error = if (searchQueue.isEmpty()) "此范围没有支持且允许搜索的源，请选择来源或刷新目录" else null)
        searchMore()
    }

    fun searchMore() {
        if (_search.value.loading || searchQueue.isEmpty()) return
        val sources = searchQueue.take(SourceSearchResolver.BATCH_SIZE)
        searchQueue = searchQueue.drop(sources.size)
        runSearchBatch(sources, emptyMap())
    }

    fun searchSourceMore(sourceId: String) = searchSourcesMore(listOf(sourceId))

    /**
     * 多源一并续搜（优化20 聚合视图）：失败源一键全重试、还有下一页的源
     * 一键全加载，不再逐源点。页码沿用各组 page+1（失败组 page 已回退，
     * 重试仍请求原页）；单批上限内分片由 runSearchBatch 的并发信号量兜底，
     * 超出 MAX_BATCH 只取前段，余下仍可再点。
     */
    fun searchSourcesMore(sourceIds: List<String>) {
        if (_search.value.loading) return
        val targets = _search.value.groups
            .filter { it.source.id in sourceIds && (it.hasMore || it.error != null) }
            .take(SourceSearchResolver.MAX_BATCH)
        if (targets.isEmpty()) return
        runSearchBatch(targets.map { it.source },
            targets.associate { it.source.id to it.page + 1 })
    }

    private fun runSearchBatch(sources: List<SearchSource>, pages: Map<String, Int>) {
        val request = ++searchGeneration
        val oldGroups = _search.value.groups
        val sourceIds = sources.map { it.id }.toSet()
        val loadingGroups = oldGroups.map { if (it.source.id in sourceIds) it.copy(loading = true, error = null) else it } +
            sources.filter { source -> oldGroups.none { it.source.id == source.id } }.map { SourceSearchGroup(it, loading = true) }
        _search.value = _search.value.copy(loading = true, cancelled = false, error = null, groups = loadingGroups,
            hasMoreSources = searchQueue.isNotEmpty())
        val keyword = _search.value.keyword
        // 本批缓存键在开批时定格：finally 写缓存只认这一批的键，
        // 不被随后新搜索改写的 searchCacheKey 串走。
        val batchCacheKey = searchCacheKey
        searchJob = viewModelScope.launch {
            // 本批是否仍是当前搜索：代次+关键词双认。所有发布都在
            // 锁内复核——锁外先查再等锁的窗口里新搜索可能已换词，
            // 旧批结果若照样发布就会把上一词的结果串进新词页面。
            fun isCurrent() = request == searchGeneration && _search.value.keyword == keyword
            try {
                // 回调来自 IO 并发线程：合并加锁防竞态，发布 250ms 节流
                // （旧版逐源直写状态，播放页随每个结果高频重组）；尾巴在 finally 刷出。
                var pending: List<SourceSearchGroup>? = null
                var lastPublishMs = 0L
                searchResolver.batch(sources, keyword, searchQuick, pages) { result ->
                    synchronized(searchPublishLock) {
                        if (isCurrent()) {
                            val base = pending ?: _search.value.groups
                            val groups = base.map { previous ->
                                if (previous.source.id != result.source.id) previous else if (result.error != null)
                                    previous.copy(loading = false, error = result.error)
                                else {
                                    // 组内按标题贴近关键词排序（精确>前缀>包含>其他，
                                    // 同级保原序）；续页新到的精确命中也能升到组首。
                                    val merged = dev.yingzhou.app.ui.search.sortSearchResultsByTitle(
                                        keyword,
                                        (previous.items + result.items).distinctBy { it.key })
                                    result.copy(items = merged, hasMore = result.hasMore &&
                                        (previous.page == 0 || merged.size > previous.items.size))
                                }
                            }
                            pending = groups
                            val now = System.currentTimeMillis()
                            if (now - lastPublishMs >= 250) {
                                lastPublishMs = now
                                _search.value = _search.value.copy(groups = groups,
                                    searched = groups.count { !it.loading })
                            }
                        }
                    }
                }
                synchronized(searchPublishLock) {
                    if (isCurrent()) {
                        pending?.let { groups ->
                            _search.value = _search.value.copy(groups = groups,
                                searched = groups.count { !it.loading })
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                synchronized(searchPublishLock) {
                    if (isCurrent()) _search.value = _search.value.copy(error = "本批搜索失败，请重试")
                }
            }
            finally {
                // 收尾同样锁内复核：旧批 finally 不得把新搜索的
                // loading 打掉、给新组标错、或替新搜索连批/写缓存。
                var chainMore = false
                synchronized(searchPublishLock) {
                    if (isCurrent()) {
                        _search.value = _search.value.copy(loading = false,
                            groups = _search.value.groups.map { if (it.loading) it.copy(loading = false, error = "搜索未完成，可重试") else it })
                        // 自动连批：一次搜索流式搜完所有来源，不再让用户逐批点“搜索下一批”（旧版卡顿感主因）。
                        // 结果逐组增量上屏，随时可取消；队列空了才写缓存。
                        if (searchQueue.isNotEmpty() && !_search.value.cancelled) chainMore = true
                        else if (!_search.value.cancelled && batchCacheKey.isNotEmpty() &&
                            batchCacheKey == searchCacheKey &&
                            _search.value.groups.isNotEmpty() &&
                            _search.value.groups.none { it.loading } &&
                            // 含失败源的结果不进缓存：同词重搜要真重试失败源，
                            // 不能把上次的失败当完整结果直接端回来。
                            _search.value.groups.none { it.error != null }) {
                            searchCache[batchCacheKey] = _search.value.groups
                        }
                    }
                }
                if (chainMore && request == searchGeneration) searchMore()
            }
        }
    }

    fun toggleFavorite(item: PlaybackItem) {
        if (library.isFavorite(item.sourceId, item.vodId)) library.removeFavorite(item.sourceId, item.vodId)
        else library.addFavorite(item.favoriteEntry())
        val current = (_state.value as? LoadState.Success<Resolved>)?.data?.item
        if ((recommendationAnchor?.sourceId == item.sourceId && recommendationAnchor?.vodId == item.vodId) ||
            (current?.sourceId == item.sourceId && current.vodId == item.vodId))
            _isFavorite.value = library.isFavorite(item.sourceId, item.vodId)
    }

    /** Resolve on the playback snapshot, then publish for the screen's service acceptance effect. */
    fun openRecommendation(vod: Vod) {
        val anchor = recommendationAnchor ?: return
        val resolver = recommendationResolver ?: return
        if (vod.vodId.isBlank() || _recommendations.value.items.none { it.vodId == vod.vodId }) return
        val gen = ++generation
        resolveJob?.cancel()
        PlaybackSource.release(pendingKey)
        pendingKey = ""
        _recommendationOpening.value = true
        _loadStage.value = PlaybackLoadStage.DETAIL
        resolveJob = viewModelScope.launch {
            try {
                val detail = resolver.detail(vod.vodId)
                if (gen != generation) return@launch
                val groups = PlayUrlParser.parse(detail.vodPlayFrom, detail.vodPlayUrl)
                val group = dev.yingzhou.app.data.identity.IdentityWiring.pickStartupGroup(
                    groups, healthByGroup = healthMap(anchor.sourceId, groups),
                    nowMs = System.currentTimeMillis())
                if (group < 0) throw YingzhouException("该推荐没有可用选集")
                val episode = groups[group].episodes.indexOfFirst { it.url.isNotBlank() }
                resolveWithAutoSwitch(gen, detail, groups, group, episode, anchor.sourceId, RecommendationSnapshot.from(anchor))
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                if (gen == generation) _recommendations.value = _recommendations.value.copy(error = "打开推荐超时，请重试")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (gen == generation) _recommendations.value = _recommendations.value.copy(error = "该推荐暂时无法播放，请重试或选择其他条目")
            } finally {
                if (gen == generation) _recommendationOpening.value = false
            }
        }
    }

    fun openSearchResult(result: SourceSearchResult) {
        if (result.vod.vodId.isBlank() || _search.value.groups.none { group -> group.items.any { it == result } }) return
        val gen = ++generation
        resolveJob?.cancel()
        PlaybackSource.release(pendingKey)
        pendingKey = ""
        _search.value = _search.value.copy(opening = true, error = null)
        _loadStage.value = PlaybackLoadStage.DETAIL
        resolveJob = viewModelScope.launch {
            try {
                val detail = searchResolver.detail(result)
                if (gen != generation) return@launch
                val groups = PlayUrlParser.parse(detail.vodPlayFrom, detail.vodPlayUrl)
                val group = dev.yingzhou.app.data.identity.IdentityWiring.pickStartupGroup(
                    groups, healthByGroup = healthMap(result.origin.sourceId, groups),
                    nowMs = System.currentTimeMillis())
                if (group < 0) throw YingzhouException("该结果没有可用选集")
                val episode = groups[group].episodes.indexOfFirst { it.url.isNotBlank() }
                resolveWithAutoSwitch(gen, detail, groups, group, episode, result.origin.sourceId, result.origin)
            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                if (gen == generation) _search.value = _search.value.copy(error = "打开结果超时，请重试")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (gen == generation) _search.value = _search.value.copy(error = "该结果暂时无法播放，请重试或选择其他条目") }
            finally { if (gen == generation) _search.value = _search.value.copy(opening = false) }
        }
    }

    private fun autoTarget(vod: Vod, groups: List<PlayGroup>, sourceId: String): Pair<Int, Int> {
        // 元数据历史（只开过详情）的 0/0 不是坐标，不采用，走默认最优线路。
        val history = library.findHistory(sourceId, vod.vodId)
            ?.takeUnless { it.isMetadataOnly }
        val saved = history?.let { groups.getOrNull(it.groupIndex)?.episodes?.getOrNull(it.episodeIndex) }
        // CMS 线路更新后集地址常变：同线路同集号仍可播就回该集，不从第一集重播。
        if (history != null && saved != null && saved.url.isNotBlank())
            return history.groupIndex to history.episodeIndex
        // 线路D跨源续播：同源无真播放历史时，按统一身份找其他源同作
        // 进度，同集/下一集接续（最近集降级无明示通道，不接，见 IdentityWiring）。
        val health = healthMap(sourceId, groups)
        val now = System.currentTimeMillis()
        val cross = dev.yingzhou.app.data.identity.IdentityWiring.crossResumeTarget(
            library.history(), vod, sourceId, groups,
            dev.yingzhou.app.data.identity.IdentityWiring.rankedGroupOrder(
                groups, healthByGroup = health, nowMs = now))
        if (cross != null) return cross.groupIndex to cross.episodeIndex
        // 默认择优线路（直链优先+健康/清晰度/冷却），第一条常是网盘/解析线。
        val first = dev.yingzhou.app.data.identity.IdentityWiring.pickStartupGroup(
            groups, healthByGroup = health, nowMs = now)
        if (first < 0) throw YingzhouException("没有可用的播放选集",
            "详情未返回任何播放地址（vod_play_url 为空或全空），可换站源搜同名。")
        return first to groups[first].episodes.indexOfFirst { it.url.isNotBlank() }
    }

    private fun openSearchTarget(result: SourceSearchResult, groupIndex: Int, episodeIndex: Int) {
        val gen = ++generation
        resolveJob?.cancel()
        PlaybackSource.release(pendingKey); pendingKey = ""
        _state.value = LoadState.Loading
        resolveJob = viewModelScope.launch {
            attempt(gen) {
                // A chapter tap must keep the original directory snapshot and index together.
                val detail = if (groupIndex >= 0 && episodeIndex >= 0 && result.vod.vodPlayUrl.isNotBlank()) result.vod
                    else searchResolver.detail(result)
                if (gen != generation) return@attempt
                val groups = PlayUrlParser.parse(detail.vodPlayFrom, detail.vodPlayUrl)
                if (groupIndex < 0 && offerDirectory(gen, detail, groups, result.origin)) return@attempt
                val target = if (groupIndex < 0) autoTarget(detail, groups, result.origin.sourceId) else groupIndex to episodeIndex
                resolveWithAutoSwitch(gen, detail, groups, target.first, target.second, result.origin.sourceId, result.origin)
            }
        }
    }

    /** Bind a browse-only snapshot for the standalone search screen; never starts playback. */
    fun attachSearchCatalog(snapshot: RecommendationSnapshot, sources: List<SearchSource>) {
        cancelSearch()
        // 目录/身份换代后旧缓存作废：源 id 相同但接口配置已变时，
        // 同词重搜不能端回旧配置的结果。
        searchCache.clear(); searchCacheKey = ""
        val placeholder = PlaybackItem("", "", PlayerData(), snapshot.sourceId, "", 0, 0, "", 0,
            Vod(), emptyList(), snapshot.extend, "", snapshot.pythonPath, snapshot.site, snapshot.kind)
        recommendationAnchor = placeholder
        _search.value = PlayerSearchState(sources = sources)
    }

    data class Resolved(val item: PlaybackItem, val requestId: Long = 0L, val force: Boolean = false, val directoryOnly: Boolean = false) {
        val title get() = item.title
        val episodeName get() = item.episodeName
        val data get() = item.data
        val sourceId get() = item.sourceId
        val vodId get() = item.vodId
        val groupIndex get() = item.groupIndex
        val episodeIndex get() = item.episodeIndex
        val episodeToken get() = item.episodeToken
        val resumeMs get() = item.resumeMs
    }

    fun restore(item: PlaybackItem) {
        _loadStage.value = null
        generation++
        resolveJob?.cancel()
        _recommendationOpening.value = false
        _search.value = _search.value.copy(opening = false)
        if (pendingKey != item.sourceKey) PlaybackSource.release(pendingKey)
        pendingKey = ""
        bindPane(item)
        loadedSourceId = item.sourceId
        sourceExtend = item.sourceExtend
        pythonPath = item.pythonPath
        site = item.subscriptionSite
        sourceKind = item.sourceKind
        _vod.value = item.vod
        _groups.value = item.groups
        _groupIndex.value = item.groupIndex
        _episodeIndex.value = item.episodeIndex
        val restored = Resolved(item, generation)
        prepared = restored
        _state.value = LoadState.Success(restored)
    }

    /** Ignore queued effects once a newer selection supersedes their delivered result. */
    fun isCurrent(result: Resolved): Boolean = (_state.value as? LoadState.Success<Resolved>)?.data === result

    fun isPrepared(result: Resolved): Boolean = prepared === result

    /** Only service-originated navigation may restore an already accepted VM selection. */
    fun canRestorePlayback(): Boolean {
        val current = (_state.value as? LoadState.Success<Resolved>)?.data ?: return false
        return !_recommendationOpening.value && !_search.value.opening && isPrepared(current)
    }

    fun open(vodId: String, groupIndex: Int, episodeIndex: Int) {
        dev.yingzhou.app.player.StartupTimer.start()
        generation++
        val gen = generation
        val requested = PlaybackNavigation.takeTarget(vodId, groupIndex, episodeIndex)
        if (requested != null) { restore(requested); return }
        val searchTarget = SearchPlaybackTarget.take(vodId)
        if (searchTarget != null) { openSearchTarget(searchTarget, groupIndex, episodeIndex); return }
        val source = library.currentSourceId()
        loadedSourceId = source
        sourceExtend = AppGraph.settings.sourceExtend
        val active = PlaybackService.state.value.item
        if (active != null && active.matches(source, vodId, groupIndex, episodeIndex)) {
            restore(active)
            return
        }
        resolveJob?.cancel()
        _recommendationOpening.value = false
        _search.value = _search.value.copy(opening = false)
        PlaybackSource.release(pendingKey)
        pendingKey = ""
        _groupIndex.value = groupIndex
        _episodeIndex.value = episodeIndex
        _loadStage.value = PlaybackLoadStage.DETAIL
        _state.value = LoadState.Loading
        resolveJob = viewModelScope.launch {
            attempt(gen) {
                repo.awaitReady()
                site = repo.selectedSite()
                sourceKind = repo.activeKind?.name.orEmpty()
                // 播放快照同样分发网盘登录态（此前只浏览线分发，播放绕过）。
                sourceExtend = dev.yingzhou.app.cloudpan.CloudPanCredentialDistributor
                    .distributeForSite(site?.name.orEmpty(), site?.api.orEmpty(),
                        site?.extend ?: AppGraph.settings.sourceExtend,
                        dev.yingzhou.app.cloudpan.CloudPanStore(
                            AppGraph.settings.applicationContext))
                pythonPath = if (sourceKind == "PYTHON") site?.let { repo.subscriptions.pythonPath(it) }
                    ?: AppGraph.settings.activeSourcePath else ""
                val vod = repo.detail(vodId) ?: throw YingzhouException("找不到该条目")
                dev.yingzhou.app.player.StartupTimer.mark(dev.yingzhou.app.player.StartupTimer.Stage.DETAIL)
                if (gen != generation || source != library.currentSourceId()) return@attempt
                val parsed = PlayUrlParser.parse(vod.vodPlayFrom, vod.vodPlayUrl)
                _vod.value = vod
                _groups.value = parsed
                _loadStage.value = PlaybackLoadStage.RESOLVE
                val origin = RecommendationSnapshot(source, pythonPath, sourceExtend, sourceKind, site)
                if (groupIndex < 0 && offerDirectory(gen, vod, parsed, origin)) return@attempt
                val target = if (groupIndex < 0) autoTarget(vod, parsed, source) else groupIndex to episodeIndex
                resolveWithAutoSwitch(gen, vod, parsed, target.first, target.second, source)
            }
        }
    }

    fun switchEpisode(groupIndex: Int, episodeIndex: Int) = selectEpisode(groupIndex, episodeIndex, force = false)

    /** Explicit retry refreshes an expired URL or failed renderer even for the same episode. */
    fun retryEpisode(groupIndex: Int, episodeIndex: Int) = selectEpisode(groupIndex, episodeIndex, force = true)

    private fun selectEpisode(groupIndex: Int, episodeIndex: Int, force: Boolean) {
        val vod = _vod.value ?: return
        val groups = _groups.value
        val origin = RecommendationSnapshot(loadedSourceId, pythonPath, sourceExtend, sourceKind, site)
        val selection = episodeRequest(origin, vod, groups, groupIndex, episodeIndex)
        // A repeated tap must not cancel/recreate the same in-flight or delivered lease.
        if (!force && selection != null && resolvingGeneration == generation && resolvingSelection == selection && resolveJob?.isActive == true) return
        val current = (_state.value as? LoadState.Success<Resolved>)?.data
        if (!force && selection != null && current != null && !current.directoryOnly && episodeRequest(current.item) == selection) {
            // A delivered episode remains visible while another title resolves. Selecting it
            // explicitly supersedes that pending title, without releasing the accepted lease.
            val differentRequest = _recommendationOpening.value || _search.value.opening ||
                (resolveJob?.isActive == true && (resolvingGeneration != generation || resolvingSelection != selection))
            if (differentRequest) {
                generation++
                resolveJob?.cancel()
                resolveJob = null
                if (pendingKey != current.item.sourceKey) {
                    PlaybackSource.release(pendingKey)
                    pendingKey = ""
                }
                resolvingSelection = selection
                resolvingGeneration = generation
                _recommendationOpening.value = false
                _search.value = _search.value.copy(opening = false)
            }
            // Before acceptance, resume still follows the latest exact-token history.
            // Refresh metadata without re-resolving or releasing its pending source slot.
            if (pendingKey.isNotBlank() && pendingKey == current.item.sourceKey)
                _state.value = LoadState.Success(current.copy(item = current.item.copy(resumeMs = resumeFor(current.item.sourceId,
                    current.item.vod, current.item.groups, groupIndex, episodeIndex, current.episodeToken))))
            return
        }
        dev.yingzhou.app.player.StartupTimer.start()
        generation++
        val gen = generation
        resolveJob?.cancel()
        _recommendationOpening.value = false
        _search.value = _search.value.copy(opening = false)
        PlaybackSource.release(pendingKey)
        pendingKey = ""
        _groupIndex.value = groupIndex
        _episodeIndex.value = episodeIndex
        _loadStage.value = if (prepared != null && groupIndex != prepared!!.item.groupIndex)
            PlaybackLoadStage.SWITCH_LINE else PlaybackLoadStage.RESOLVE
        _state.value = LoadState.Loading
        resolvingSelection = selection
        resolvingGeneration = gen
        resolveJob = viewModelScope.launch {
            attempt(gen) {
                resolveWithAutoSwitch(gen, vod, groups, groupIndex, episodeIndex, origin.sourceId, origin, force)
            }
        }
    }

    private fun episodeRequest(origin: RecommendationSnapshot, vod: Vod, groups: List<PlayGroup>, group: Int, episode: Int): EpisodeRequest? {
        val line = groups.getOrNull(group) ?: return null
        val token = line.episodes.getOrNull(episode)?.url?.takeIf { it.isNotBlank() } ?: return null
        return EpisodeRequest(origin, dev.yingzhou.app.player.PlaybackIdentity(origin.sourceId, vod.vodId, group, episode, token), line.name)
    }

    private fun episodeRequest(item: PlaybackItem) = EpisodeRequest(RecommendationSnapshot.from(item), item.identity,
        item.groups.getOrNull(item.groupIndex)?.name.orEmpty())

    fun nextEpisode(): Boolean {
        val group = _groups.value.getOrNull(_groupIndex.value) ?: return false
        val next = dev.yingzhou.app.player.PlaybackChainRules.stepPlayable(
            group.episodes.map { it.url }, _episodeIndex.value, 1) ?: return false
        switchEpisode(_groupIndex.value, next)
        return true
    }

    private suspend fun attempt(gen: Long, block: suspend () -> Unit) {
        try { block() }
        catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            if (gen == generation) { _loadStage.value = null
                _state.value = LoadState.Failure("解析播放地址超时：源站无响应或解析太慢，可重试或换线路", "超时") }
        }
        catch (e: CancellationException) { throw e }
        catch (e: YingzhouException) {
            if (gen == generation) { _loadStage.value = null
                _state.value = LoadState.Failure(e.message ?: "解析失败", e.detail) }
        } catch (e: Exception) {
            if (gen == generation) { _loadStage.value = null; _state.value = LoadState.Failure(
                "解析播放地址失败：${e.message?.take(80)?.ifBlank { null } ?: e.javaClass.simpleName}。可重试或换线路",
                e.javaClass.simpleName) }
        }
    }

    private fun offerDirectory(gen: Long, vod: Vod, groups: List<PlayGroup>, origin: RecommendationSnapshot,
        groupIndex: Int = -1, episodeIndex: Int = -1): Boolean {
        val type = dev.yingzhou.app.reader.ReaderEntryRules.kind(vod, groups,
            origin.pythonPath.ifBlank { origin.site?.name.orEmpty() })
        if (type == ContentKind.VIDEO) return false
        if (gen != generation) return true
        loadedSourceId = origin.sourceId; pythonPath = origin.pythonPath; sourceExtend = origin.extend
        site = origin.site; sourceKind = origin.kind
        // 书阁继续阅读带章节坐标：目录位落到上次章节（越界钳制到
        // 可用范围），不再恒回第 1 章；无坐标仍从首章目录开始。
        val safeGroup = groupIndex.takeIf { it in groups.indices } ?: 0
        val episodes = groups.getOrNull(safeGroup)?.episodes.orEmpty()
        val safeEpisode = episodeIndex.takeIf { it in episodes.indices } ?: 0
        _vod.value = vod; _groups.value = groups
        _groupIndex.value = safeGroup; _episodeIndex.value = safeEpisode
        val first = episodes.getOrNull(safeEpisode)
        val data = PlayerData(url = if (type == ContentKind.TEXT) "novel://" else "pics://",
            contentType = if (type == ContentKind.TEXT) "novel" else "pics")
        val item = PlaybackItem(vod.vodName, first?.name.orEmpty(), data, origin.sourceId, vod.vodId,
            safeGroup, safeEpisode, first?.url.orEmpty(), 0, vod, groups, origin.extend, "", origin.pythonPath, origin.site, origin.kind)
        _isFavorite.value = library.isFavorite(origin.sourceId, vod.vodId)
        _state.value = LoadState.Success(Resolved(item, gen, directoryOnly = true))
        return true
    }

    /**
     * 取址失败自动换线（首播/推荐/搜索/切集统一走这里；旧逻辑只有切集有，
     * 且按下标无限试、每条最长 60 秒）。顺序直链优先、网盘垫底，最多再试 3 条；
     * 全失败抛逐线人话诊断汇总（带源站坏证据标注），不再只报最后一条的错。
     * 阅读/PUSH/TG/HTML 的 token 与线路绑定，不自动换线。
     */
    private suspend fun resolveWithAutoSwitch(gen: Long, vod: Vod, groups: List<PlayGroup>,
        groupIndex: Int, episodeIndex: Int, sourceId: String,
        origin: RecommendationSnapshot = RecommendationSnapshot(sourceId, pythonPath, sourceExtend, sourceKind, site),
        force: Boolean = false) {
        try {
            resolve(gen, vod, groups, groupIndex, episodeIndex, sourceId, origin, force)
            recordLine(sourceId, groups, groupIndex, success = true)
            return
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            // 业务超时不是用户取消：走下面的换线逻辑（以普通异常形态继续）。
            return resolveWithAutoSwitchAfterFailure(gen, vod, groups, groupIndex, episodeIndex, sourceId, origin, force, e)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            return resolveWithAutoSwitchAfterFailure(gen, vod, groups, groupIndex, episodeIndex, sourceId, origin, force, e)
        }
    }

    /**
     * 线路D起播自愈：失败类经 IdentityWiring.failureKindOf 映射后由
     * PlaybackSelfHealRules.decide 决定重试同线/换线/放弃（次数封顶、
     * 试过的线不再试）；换线目标按 IdentityWiring 有效分序取
     * （decide 内置 ranker 不知 lineRank，直链优先口径在此层守住）。
     * 网盘线只在无非网盘备选时进候选池、最多换 3 条备选——与旧
     * autoSwitchOrder 口径一致。每条线取址成败回写 LineHealthStore。
     * 换线不等退避（换线本身已耗时），重试同线按决策退避等待。
     */
    private suspend fun resolveWithAutoSwitchAfterFailure(gen: Long, vod: Vod, groups: List<PlayGroup>,
        groupIndex: Int, episodeIndex: Int, sourceId: String,
        origin: RecommendationSnapshot, force: Boolean, e: Exception) {
        if (!dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.autoSwitchSource ||
            origin.kind in setOf("LEGADO", "LOCAL", "PUSH", "TG", "HTML")) throw e
        fun diagnose(error: Exception) = dev.yingzhou.app.player.LineFailureDiagnosis.classify(
            (error.message.orEmpty() + " " + ((error as? YingzhouException)?.detail.orEmpty())))
        val wiring = dev.yingzhou.app.data.identity.IdentityWiring
        val heal = dev.yingzhou.app.data.identity.PlaybackSelfHealRules
        // 候选池：目标集可播；有非网盘线时网盘线不进池（没登录试了也白试）。
        val playable = groups.indices.filter {
            groups[it].episodes.getOrNull(episodeIndex)?.url?.isNotBlank() == true
        }
        val nonPan = playable.filter {
            dev.yingzhou.app.player.PlaybackChainRules.lineRank(
                groups[it].name, groups[it].episodes[episodeIndex].url) < 60
        }
        val pool = nonPan.ifEmpty { playable }.toSet()
        val tried = mutableListOf(groups.getOrNull(groupIndex)?.name.orEmpty() to diagnose(e))
        recordLine(sourceId, groups, groupIndex, success = false)
        var current = groupIndex
        var lastError: Exception = e
        var attempt = 0
        var switches = 0
        val abandoned = mutableSetOf<Int>()
        while (true) {
            if (gen != generation) return
            val health = healthMap(sourceId, groups)
            val candidates = wiring.candidatesOf(groups, episodeIndex, sourceId, health, current)
                .filter { it.lineId.toInt() in pool }
            val decision = heal.decide(
                failure = wiring.failureKindOf(diagnose(lastError).kind),
                attempt = attempt,
                currentLineId = current.toString(),
                triedLineIds = abandoned.map { it.toString() }.toSet(),
                candidates = candidates,
                nowMs = System.currentTimeMillis(),
            )
            val target = when (decision.action) {
                dev.yingzhou.app.data.identity.RecoveryAction.RETRY_SAME -> current
                dev.yingzhou.app.data.identity.RecoveryAction.SWITCH_LINE -> {
                    if (switches >= 3) null
                    else wiring.rankedGroupOrder(groups, episodeIndex, health, System.currentTimeMillis())
                        .firstOrNull { it in pool && it != current && it !in abandoned }
                }
                else -> null
            } ?: throw YingzhouException(
                "已自动换线 ${tried.size} 条仍播不了",
                dev.yingzhou.app.player.LineFailureDiagnosis.summary(tried))
            if (target != current) {
                abandoned += current
                switches++
                current = target
                _loadStage.value = PlaybackLoadStage.SWITCH_LINE
                _groupIndex.value = target
            } else if (decision.delayMs > 0) {
                kotlinx.coroutines.delay(decision.delayMs)
                if (gen != generation) return
            }
            try {
                resolve(gen, vod, groups, current, episodeIndex, sourceId, origin, force)
                recordLine(sourceId, groups, current, success = true)
                return
            } catch (te: kotlinx.coroutines.TimeoutCancellationException) {
                lastError = te
                tried += groups[current].name to
                    dev.yingzhou.app.player.LineFailureDiagnosis.classify("解析超时")
            } catch (ce: CancellationException) { throw ce }
            catch (ae: Exception) {
                lastError = ae
                tried += groups[current].name to diagnose(ae)
            }
            recordLine(sourceId, groups, current, success = false)
            // 重试同线再失败：该线进已试集，下轮决策只能换线/放弃。
            if (decision.action == dev.yingzhou.app.data.identity.RecoveryAction.RETRY_SAME) {
                abandoned += current
            }
            attempt++
        }
    }

    private suspend fun resolve(gen: Long, vod: Vod, groups: List<PlayGroup>, groupIndex: Int,
                                episodeIndex: Int, sourceId: String,
                                origin: RecommendationSnapshot = RecommendationSnapshot(sourceId, pythonPath, sourceExtend, sourceKind, site),
                                force: Boolean = false) {
        val pythonPath = origin.pythonPath
        val sourceExtend = origin.extend
        val sourceKind = origin.kind
        val site = origin.site
        // 用户已点播放：详情/全局预载与头部下载让路首帧，不抢带宽。
        dev.yingzhou.app.player.PreloadCoordinator.cancelBackground()
        prefetchJob?.cancel()
        val group = groups.getOrNull(groupIndex) ?: throw YingzhouException("没有可用的播放线路")
        val episode = group.episodes.getOrNull(episodeIndex) ?: throw YingzhouException("没有该集")
        if (episode.url.isBlank()) throw YingzhouException("该集没有播放地址", "详情返回的原始选集 token 为空。")
        resolvingSelection = episodeRequest(origin, vod, groups, groupIndex, episodeIndex)
        resolvingGeneration = gen
        // 加载遮罩要显示目标集/线路：同片解析开始就发布目标索引；
        // 推荐/搜索打开异片时不覆盖当前片快照，失败后选集仍对当前片。
        if (_vod.value?.vodId == vod.vodId) {
            _groups.value = groups
            _groupIndex.value = groupIndex; _episodeIndex.value = episodeIndex
        }
        if (_loadStage.value == null) _loadStage.value = PlaybackLoadStage.RESOLVE
        val traceId = dev.yingzhou.app.diagnostics.SessionDiagnostics.request()
        fun stage(title: String, detail: String = "", level: String = "INFO") =
            dev.yingzhou.app.diagnostics.SessionDiagnostics.stage(title, traceId, detail, level)
        stage("手动选集开始解析", "第 ${episodeIndex + 1} 集 · $sourceKind")
        val key = if (pythonPath.isNotBlank() || sourceKind == "JAR") PlaybackSource.newKey(sourceKind) else ""
        var delivered = false
        // 起播预算：有备选线且开自动换线时首线只等 20 秒就让位换线，
        // 不再黑屏 60 秒；无备选/网盘线仍给足 60 秒（StartupBudgetRules）。
        val hasAlternate = groups.indices.any { index ->
            index != groupIndex &&
                groups[index].episodes.getOrNull(episodeIndex)?.url?.isNotBlank() == true
        }
        val resolveBudgetMs = dev.yingzhou.app.player.StartupBudgetRules.resolveTimeoutMs(
            hasAlternate = hasAlternate,
            autoSwitch = dev.yingzhou.app.player.advanced.PlaybackUpgradeFlags.autoSwitchSource,
            panLine = dev.yingzhou.app.player.PlaybackChainRules.lineRank(group.name, episode.url) >= 60,
        )
        val data = try {
            val result = kotlinx.coroutines.withTimeoutOrNull(resolveBudgetMs) {
                PlaybackSource.resolve(sourceId, sourceExtend, group.name, episode.url, key, pythonPath, site, sourceKind, vod.vodId)
            } ?: throw YingzhouException("解析播放地址超时（${resolveBudgetMs / 1000} 秒）",
                "线路「${group.name}」源站无响应或网盘转码太慢，可换一条线路。")
            if (gen != generation) { stage("旧选集解析结果已丢弃"); return }
            stage("手动选集解析完成", "第 ${episodeIndex + 1} 集")
            pendingKey = key
            delivered = true
            result
        } catch (e: CancellationException) { stage("手动选集已取消"); throw e }
        catch (e: Throwable) { stage("手动选集解析失败", e.javaClass.simpleName, "ERROR"); throw e }
        finally { if (!delivered) PlaybackSource.release(key) }
        val resume = resumeFor(sourceId, vod, groups, groupIndex, episodeIndex, episode.url)
        _vod.value = vod
        _groups.value = groups
        _groupIndex.value = groupIndex
        _episodeIndex.value = episodeIndex
        dev.yingzhou.app.player.StartupTimer.mark(dev.yingzhou.app.player.StartupTimer.Stage.RESOLVE)
        _loadStage.value = PlaybackLoadStage.STARTING
        _state.value = LoadState.Success(Resolved(PlaybackItem(vod.vodName, episode.name, data,
            sourceId, vod.vodId, groupIndex, episodeIndex, episode.url, resume, vod, groups, sourceExtend, key, pythonPath, site, sourceKind), gen, force))
        prefetchNext(sourceId, vod, groups, groupIndex, episodeIndex, origin)
    }

    /**
     * 下一集预载层（只无状态站源 CMS/T4/LIVE）：后台先把下一集取址
     * 还原进短缓存、媒体头部（含 HLS 首分片）进磁盘缓存，点下一集/
     * 自动连播直接起播。py/jar 取址绑播放槽位，预取会串槽，一律不碰。
     *
     * 与旧版区别：过 [dev.yingzhou.app.player.PreloadPlanner] 门控
     * （开关/WiFi-移动策略/省流/电量/缓存空间，旧版无条件执行、
     * 移动流量也下 8MB），且延迟 8 秒避开当前集首帧窗口再执行
     * （旧版取链一完成就与首帧抢带宽）。失败静默。
     */
    private fun prefetchNext(sourceId: String, vod: Vod, groups: List<PlayGroup>,
                             groupIndex: Int, episodeIndex: Int, origin: RecommendationSnapshot) {
        if (!dev.yingzhou.app.player.PreloadCoordinator.isStateless(origin.kind, origin.pythonPath)) return
        val group = groups.getOrNull(groupIndex) ?: return
        val nextIndex = dev.yingzhou.app.player.PlaybackChainRules.stepPlayable(
            group.episodes.map { it.url }, episodeIndex, 1) ?: return
        val next = group.episodes.getOrNull(nextIndex) ?: return
        if (next.url.isBlank()) return
        val upcoming = group.episodes.drop(nextIndex).count { it.url.isNotBlank() }
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // 避开首帧窗口：当前集先攒够缓冲，预载再进场。
            kotlinx.coroutines.delay(8_000L)
            val context = AppGraph.settings.applicationContext
            val decision = dev.yingzhou.app.player.PreloadPlanner.nextEpisode(
                dev.yingzhou.app.player.PreloadSettingsStore(context).read(),
                dev.yingzhou.app.player.NetworkEnv.read(context),
                dev.yingzhou.app.player.PlaybackDiskCache.freeBytes(context),
                // 本层拿不到实时剩余时长（service 持有），传 0=未知；
                // 已用 8 秒延迟 + 限并发保证不与首帧抢带宽。
                remainingMs = 0L,
                upcomingCount = upcoming,
            )
            if (!decision.enabled) return@launch
            dev.yingzhou.app.player.PreloadCoordinator.prefetchEpisode(
                context, sourceId, origin.extend, group.name, next.url,
                origin.site, origin.kind, vod.vodId, decision,
            )?.join()
        }
    }

    private fun resumeFor(sourceId: String, vod: Vod, groups: List<PlayGroup>,
                          group: Int, episode: Int, token: String): Long {
        val existing = library.findHistory(sourceId, vod.vodId)
        if (existing != null && !existing.isMetadataOnly) {
            // 同集换线（手动/自动/失败一键换线）也要续播：线路与 token 不同但集号相同，
            // 此前要求同线路同 token，换线恒从头播。
            val sameEpisode = existing.episodeIndex == episode &&
                (existing.episodeUrl == token || existing.groupIndex != group)
            if (sameEpisode) {
                // 同源同集已看完不让跨源旧进度复活；未看完带同源进度。
                return if (existing.durationMs <= 0 ||
                    existing.positionMs < existing.durationMs - 1500) existing.positionMs else 0L
            }
        }
        // 线路D跨源续播：同源无同集进度时，按统一身份找其他源同作同集进度。
        return dev.yingzhou.app.data.identity.IdentityWiring.crossResumePositionMs(
            library.history(), vod, sourceId, groups, group, episode)
    }

    /** Only service acceptance transfers source-slot ownership away from this ViewModel. */
    fun markPrepared(item: Resolved) {
        prepared = item
        loadedSourceId = item.item.sourceId
        sourceExtend = item.item.sourceExtend
        pythonPath = item.item.pythonPath
        site = item.item.subscriptionSite
        sourceKind = item.item.sourceKind
        if (pendingKey == item.item.sourceKey) pendingKey = ""
        bindPane(item.item)
    }

    /**
     * 取消正在进行的取址/解析（加载遮罩「取消」）：有已接受的当前集就回到它，
     * 不停播、不丢选集快照；没有则回 Idle 由页面返回。
     */
    fun cancelResolve() {
        generation++
        resolveJob?.cancel()
        resolveJob = null
        if (pendingKey != prepared?.item?.sourceKey) PlaybackSource.release(pendingKey)
        pendingKey = ""
        _recommendationOpening.value = false
        _search.value = _search.value.copy(opening = false)
        _loadStage.value = null
        val current = prepared
        if (current != null) {
            _vod.value = current.item.vod
            _groups.value = current.item.groups
            _groupIndex.value = current.item.groupIndex
            _episodeIndex.value = current.item.episodeIndex
            _state.value = LoadState.Success(current)
        } else _state.value = LoadState.Idle
    }

    /** Page disposal invalidates late resolution; accepted keys belong to service/Reader owners. */
    fun cancelPlaybackRequest() {
        generation++
        resolveJob?.cancel()
        resolveJob = null
        PlaybackSource.release(pendingKey)
        pendingKey = ""
        _recommendationOpening.value = false
        _search.value = _search.value.copy(opening = false)
        _loadStage.value = null
        _state.value = LoadState.Idle
    }

    fun closePage() {
        cancelPlaybackRequest()
        cancelSearch()
        catalogJob?.cancel()
        paneJob?.cancel(); paneJob = null
        recommendationGeneration++
        recommendationJob?.cancel()
        recommendationResolver?.let { resolver -> cleanupScope.launch { resolver.close() } }
        recommendationResolver = null
        _recommendations.value = PlayerRecommendations()
    }

    fun reportProgress(positionMs: Long, durationMs: Long) {
        // The service saves the actual playing identity, including when UI selection is loading.
    }

    override fun onCleared() {
        cancelSearch()
        catalogJob?.cancel()
        paneJob?.cancel(); paneJob = null
        searchResolver.close()
        resolveJob?.cancel()
        recommendationGeneration++
        recommendationJob?.cancel()
        recommendationResolver?.let { resolver -> cleanupScope.launch { resolver.close() } }
        recommendationResolver = null
        PlaybackSource.release(pendingKey)
        pendingKey = ""
        super.onCleared()
    }
    fun resumePositionMs(): Long = (_state.value as? LoadState.Success<Resolved>)?.data?.resumeMs ?: 0L
}
