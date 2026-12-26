package dev.yingzhou.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.player.PlaybackService
import dev.yingzhou.app.ui.player.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val SEARCH_KEYWORD_LIMIT = 200

/**
 * 表单、历史回填与直接提交共用相同输入边界。
 * 编辑过程中保留首尾空格，避免输入法组词时发生光标跳动。
 */
internal fun boundedSearchKeyword(value: String): String =
    value.take(SEARCH_KEYWORD_LIMIT)
        .dropLastWhile { it in '\uD800'..'\uDBFF' }
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace('\t', ' ')

/** Uses the same production search state machine as the player pane, with its own lifecycle. */
open class GlobalSearchViewModel : ViewModel() {
    private val store = ViewModelStore()
    val engine = ViewModelProvider(store, ViewModelProvider.NewInstanceFactory())[PlayerViewModel::class.java]
    val history = SearchHistoryStore()
    val query = MutableStateFlow("")
    val recent = history.entries
    val state = engine.search
    private val _form = MutableStateFlow(PlayerSearchFormState())
    val form = _form.asStateFlow()
    private val _showResults = MutableStateFlow(false)
    val showResults = _showResults.asStateFlow()
    private val _catalogLoading = MutableStateFlow(false)
    val catalogLoading = _catalogLoading.asStateFlow()
    private val _catalogError = MutableStateFlow<String?>(null)
    val catalogError = _catalogError.asStateFlow()
    private var catalogGeneration = 0L
    private var catalogJob: Job? = null
    private var catalogReady = false
    private var submitted: PlayerSearchFormState? = null
    private var pendingWord: String? = null
    // 搜索无结果智能改写（自主想法04）：原词零结果才按候选逐条重试，
    // 明示文案走 rewriteNotice；有结果/取消/全失败不改写。
    private val _rewriteNotice = MutableStateFlow<String?>(null)
    val rewriteNotice = _rewriteNotice.asStateFlow()
    private var rewriteOriginal: String? = null
    private var rewriteQueue: List<dev.yingzhou.app.ui.search.SearchQueryRewrite.Candidate> =
        emptyList()
    private var anchor: RecommendationSnapshot? = null

    // 使用单调时间，避免系统时间调整影响短时间重复点击判断。
    private var lastSubmissionNanos: Long? = null
    private var perfSearchToken = 0L

    init {
        // 不在构造时抓来源目录：本 VM 活在根导航层、冷启动首帧构造，
        // 此前每次冷启动都白抓一遍目录（awaitReady+目录捕获与首页
        // 数据加载抢 IO）。进搜索页时 push 已调 beginSession 刷新，
        // 目录身份也以进页时刻为准（旧抓取结果进页即被作废重抓）。
        // 15 打点：提交→首个有结果的源返回。
        viewModelScope.launch {
            engine.search.collect { state ->
                maybeRewrite(state)
                if (state.groups.any { it.items.isNotEmpty() }) {
                    dev.yingzhou.app.diagnostics.PerfTrace.end(
                        "search-first-result", perfSearchToken, "搜索首结果", state.keyword)
                }
            }
        }
    }

    /**
     * 无结果改写重试：搜完（非加载/非取消/无更多批次）且总结果为 0、
     * 至少一个源正常返回（全失败是源的问题，改词没用）时，取下一候选
     * 以相同范围重搜。原词与候选都记在 rewriteOriginal/Queue，防循环。
     */
    private fun maybeRewrite(state: PlayerSearchState) {
        val original = rewriteOriginal ?: return
        if (state.loading || state.cancelled || state.hasMoreSources) return
        if (state.keyword.isBlank()) return
        if (state.groups.any { it.items.isNotEmpty() }) {
            rewriteQueue = emptyList(); return
        }
        if (state.total <= 0 || state.searched < state.total) return
        if (state.groups.isNotEmpty() &&
            state.groups.all { it.error != null }) return
        val next = rewriteQueue.firstOrNull() ?: return
        // 只在当前词是原词或上一候选时推进，避免用户手动换词后被劫持。
        if (state.keyword != original &&
            dev.yingzhou.app.ui.search.SearchQueryRewrite.candidates(original)
                .none { it.keyword == state.keyword }) return
        rewriteQueue = rewriteQueue.drop(1)
        val request = submitted ?: return
        _rewriteNotice.value = dev.yingzhou.app.ui.search.SearchQueryRewrite
            .notice(original, next)
        engine.searchSources(next.keyword, request.scope, request.selected,
            request.quick, force = true)
    }

    /** A new entry from Home follows its current source; back from results keeps the captured session. */
    fun beginSession() {
        engine.cancelSearch()
        rewriteOriginal = null; rewriteQueue = emptyList(); _rewriteNotice.value = null

        // 新会话必须重新捕获当前浏览身份，不能复用上次尚未结束的目录任务。
        catalogJob?.cancel()
        lastSubmissionNanos = null
        anchor = null
        submitted = null
        pendingWord = null
        // 新进搜索页不残留上次长词/旧结果；范围与已选来源保留。
        // 详情「搜片名」在 push 后再写关键词，不会被这里清掉。
        _form.value = _form.value.copy(keyword = "")
        query.value = ""
        _showResults.value = false
        refreshSources()
    }

    fun updateForm(value: PlayerSearchFormState) {
        val previous = _form.value
        val keyword = boundedSearchKeyword(value.keyword)

        // 输入每个字符时保持未改变的来源集合实例。
        // 外部传入的新集合仍复制为独立快照，避免后续修改污染表单。
        val selected = if (previous.selected == value.selected) {
            previous.selected
        } else {
            value.selected.toSet()
        }

        val updated = value.copy(keyword = keyword, selected = selected)
        if (updated != previous) _form.value = updated
        if (query.value != keyword) query.value = keyword
        // 目录未就绪时排队的词只认提交那一刻的输入：用户改了词
        // （打字/详情带词）就作废排队词，目录就绪后不再把旧词
        // 自动搜出来覆盖当前输入（串词）。
        val pending = pendingWord
        if (pending != null && keyword.trim() != pending) pendingWord = null
    }

    fun refreshSources() {
        // 同一次目录加载期间的重复刷新共享进行中的任务。
        // beginSession 已主动取消旧任务，因此仍可重新捕获会话身份。
        if (_catalogLoading.value && catalogJob?.isActive == true) return

        val request = ++catalogGeneration
        catalogJob?.cancel()
        catalogReady = false
        lastSubmissionNanos = null
        _catalogLoading.value = true
        _catalogError.value = null
        catalogJob = viewModelScope.launch {
            try {
                val repo = AppGraph.content
                repo.awaitReady()
                ensureActive()
                if (request != catalogGeneration) return@launch

                // Keep the original browse/playback identity across input and results destinations.
                val selected = repo.selectedSite()
                val snapshot = anchor ?: (PlaybackService.state.value.item?.let(RecommendationSnapshot::from)
                    ?: RecommendationSnapshot(AppGraph.library.currentSourceId(),
                        if (repo.activeKind?.name == "PYTHON") selected?.let { repo.subscriptions.pythonPath(it) }
                            ?: AppGraph.settings.activeSourcePath else "",
                        selected?.extend ?: AppGraph.settings.sourceExtend, repo.activeKind?.name ?: "UNSUPPORTED", selected))
                val sources = SourceSearchCatalog.capture(snapshot)

                // capture 的底层实现可能包含不可立即取消的读取。
                // 返回后再次检查，确保旧任务不会更新当前搜索引擎。
                ensureActive()
                if (request == catalogGeneration) {
                    anchor = snapshot
                    engine.attachSearchCatalog(snapshot, sources)
                    // 目录换代后剔除已失效的已选来源：旧 id 留着会在提交时被
                    // 引擎静默过滤，指定来源范围可能被过滤成空还看不出原因。
                    val pruned = dev.yingzhou.app.ui.search.pruneSelectedSources(
                        _form.value.selected, sources)
                    if (pruned != _form.value.selected) {
                        _form.value = _form.value.copy(selected = pruned)
                    }
                    catalogReady = true
                    // 目录准备期间点的历史词/货架卡不吞：就绪后自动提交，
                    // SearchScreen 观察 showResults 再进结果页，不串旧结果。
                    pendingWord?.let { word -> pendingWord = null; submitSearch(word) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (request == catalogGeneration) { pendingWord = null; _catalogError.value = "来源目录加载失败，请刷新来源后重试" }
            } finally {
                if (request == catalogGeneration) _catalogLoading.value = false
            }
        }
    }

    /** Returns true only when an actual request can be handed to the existing search engine. */
    fun submitSearch(word: String = form.value.keyword): Boolean {
        val text = boundedSearchKeyword(word.trim()).trim()
        if (text.isBlank()) return false
        if (_catalogError.value != null) return false
        if (!catalogReady || _catalogLoading.value) {
            pendingWord = text
            updateForm(form.value.copy(keyword = text))
            // 已明确提交就记历史：目录随后失败/用户退出也不丢这次输入。
            recordHistory(text)
            return false
        }

        val current = form.value
        if (current.scope == PlayerSearchScope.SELECTED && current.selected.isEmpty()) {
            return false
        }

        val request = current.copy(keyword = text, selected = current.selected.toSet())
        val now = System.nanoTime()
        val previousTime = lastSubmissionNanos

        // 搜索按钮、IME 和历史词可能在同一帧附近触发。
        // 仅合并完全相同的条件，切换范围或快速搜索选项后仍能正常提交。
        if (_showResults.value &&
            submitted == request &&
            previousTime != null &&
            now - previousTime in 0L until SUBMIT_GUARD_NANOS
        ) {
            return false
        }

        updateForm(request)
        rewriteOriginal = text
        rewriteQueue = dev.yingzhou.app.ui.search.SearchQueryRewrite.candidates(text)
        _rewriteNotice.value = null
        perfSearchToken = dev.yingzhou.app.diagnostics.PerfTrace.begin("search-first-result")
        engine.searchSources(text, request.scope, request.selected, request.quick)
        submitted = request
        lastSubmissionNanos = now
        _showResults.value = true

        recordHistory(text)

        return true
    }

    /** 历史持久化异常不应阻断已经提交的搜索和结果页导航。 */
    private fun recordHistory(text: String) {
        try {
            history.add(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 历史记录由原有存储负责，当前搜索仍然有效。
        }
    }

    /** 返回是否真正交给引擎；目录未就绪等失败不再静默吞掉，调用方可据此提示。 */
    fun search(word: String, scope: PlayerSearchScope, selected: Set<String>, quick: Boolean): Boolean {
        updateForm(PlayerSearchFormState(word, scope, selected, quick))
        return submitSearch()
    }
    fun search(): Boolean = search(query.value, form.value.scope, form.value.selected, form.value.quick)
    fun retrySearch() {
        val request = submitted ?: return
        // 显式重试始终沿用上次已提交的条件，不受短时间重复提交保护影响。
        lastSubmissionNanos = null
        engine.searchSources(request.keyword, request.scope, request.selected, request.quick, force = true)
        _showResults.value = true
    }

    fun cancelSearch() = engine.cancelSearch().also {
        lastSubmissionNanos = null
        rewriteQueue = emptyList()
        rewriteOriginal = null
        // 取消/返回即作废排队词：目录之后就绪不得再自动搜旧词、
        // 把已退出的页面又顶进结果页。
        pendingWord = null
    }

    fun leaveResults() { cancelSearch(); _showResults.value = false }
    fun loadMore() = engine.searchMore()
    override fun onCleared() {
        catalogGeneration++
        catalogJob?.cancel()
        lastSubmissionNanos = null
        store.clear()
        super.onCleared()
    }

    private companion object {
        const val SUBMIT_GUARD_NANOS = 600_000_000L
    }
}

/** Existing navigation call sites can keep the original SearchViewModel type. */
class SearchViewModel : GlobalSearchViewModel()
