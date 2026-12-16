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
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    private var anchor: RecommendationSnapshot? = null

    init { refreshSources() }

    /** A new entry from Home follows its current source; back from results keeps the captured session. */
    fun beginSession() {
        engine.cancelSearch()
        anchor = null
        submitted = null
        _showResults.value = false
        refreshSources()
    }

    fun updateForm(value: PlayerSearchFormState) {
        _form.value = value.copy(keyword = value.keyword.take(200), selected = value.selected.toSet())
        query.value = _form.value.keyword
    }

    fun refreshSources() {
        val request = ++catalogGeneration
        catalogJob?.cancel()
        catalogReady = false
        _catalogLoading.value = true
        _catalogError.value = null
        catalogJob = viewModelScope.launch {
            try {
                val repo = AppGraph.content
                repo.awaitReady()
                // Keep the original browse/playback identity across input and results destinations.
                val selected = repo.selectedSite()
                val snapshot = anchor ?: (PlaybackService.state.value.item?.let(RecommendationSnapshot::from)
                    ?: RecommendationSnapshot(AppGraph.library.currentSourceId(),
                        if (repo.activeKind?.name == "PYTHON") selected?.let { repo.subscriptions.pythonPath(it) }
                            ?: AppGraph.settings.activeSourcePath else "",
                        selected?.extend ?: AppGraph.settings.sourceExtend, repo.activeKind?.name ?: "UNSUPPORTED", selected))
                val sources = SourceSearchCatalog.capture(snapshot)
                if (request == catalogGeneration) {
                    anchor = snapshot
                    engine.attachSearchCatalog(snapshot, sources)
                    catalogReady = true
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (request == catalogGeneration) _catalogError.value = "来源目录加载失败，请刷新来源后重试"
            } finally {
                if (request == catalogGeneration) _catalogLoading.value = false
            }
        }
    }

    /** Returns true only when an actual request can be handed to the existing search engine. */
    fun submitSearch(word: String = form.value.keyword): Boolean {
        val text = word.trim().take(200)
        if (text.isBlank()) return false
        if (!catalogReady || _catalogLoading.value) return false
        val request = form.value.copy(keyword = text, selected = form.value.selected.toSet())
        updateForm(request)
        submitted = request
        history.add(text)
        engine.searchSources(text, request.scope, request.selected, request.quick)
        _showResults.value = true
        return true
    }

    fun search(word: String, scope: PlayerSearchScope, selected: Set<String>, quick: Boolean) {
        updateForm(PlayerSearchFormState(word, scope, selected, quick))
        submitSearch()
    }
    fun search() = search(query.value, form.value.scope, form.value.selected, form.value.quick)
    fun retrySearch() {
        val request = submitted ?: return
        engine.searchSources(request.keyword, request.scope, request.selected, request.quick, force = true)
    }
    fun cancelSearch() = engine.cancelSearch()
    fun leaveResults() { cancelSearch(); _showResults.value = false }
    fun loadMore() = engine.searchMore()
    override fun onCleared() {
        catalogGeneration++
        catalogJob?.cancel()
        store.clear()
        super.onCleared()
    }
}

/** Existing navigation call sites can keep the original SearchViewModel type. */
class SearchViewModel : GlobalSearchViewModel()
