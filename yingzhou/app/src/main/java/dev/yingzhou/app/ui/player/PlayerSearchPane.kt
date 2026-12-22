package dev.yingzhou.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import dev.yingzhou.app.ui.home.PlayerSearchForm
import dev.yingzhou.app.ui.home.PlayerSearchFormState

/** Inputs and submitted selection survive switching tabs and editing the query. */
private val searchFormSaver = mapSaver<PlayerSearchFormState>(
    save = { mapOf("keyword" to it.keyword, "scope" to it.scope.name,
        "selected" to ArrayList(it.selected), "quick" to it.quick) },
    restore = { values -> PlayerSearchFormState(
        keyword = values["keyword"] as? String ?: "",
        scope = PlayerSearchScope.entries.firstOrNull { it.name == values["scope"] } ?: PlayerSearchScope.CURRENT,
        selected = (values["selected"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet(),
        quick = values["quick"] as? Boolean ?: false) },
)

/** The only search host in playback: form, source picker and results stay below the video. */
@Composable
internal fun PlayerSearchPane(
    state: PlayerSearchState,
    onSearch: (String, PlayerSearchScope, Set<String>, Boolean) -> Unit,
    onMore: () -> Unit, onSourceMore: (List<String>) -> Unit, onCancel: () -> Unit,
    onOpen: (SourceSearchResult) -> Unit, onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    keywordOverride: String = "",
    historyTrigger: Int = 0,
) {
    var form by rememberSaveable(stateSaver = searchFormSaver) {
        mutableStateOf(PlayerSearchFormState(keyword = state.keyword, scope = state.scope))
    }
    var submitted by rememberSaveable(stateSaver = searchFormSaver) { mutableStateOf(form) }
    var showResults by rememberSaveable { mutableStateOf(state.keyword.isNotBlank()) }
    val savedContent = rememberSaveableStateHolder()
    val focus = LocalFocusManager.current
    fun submit(word: String = form.keyword) {
        val text = word.trim().take(200)
        if (text.isBlank() || state.loading || state.opening) return
        val request = form.copy(keyword = text, selected = form.selected.toSet())
        form = request
        submitted = request
        focus.clearFocus()
        onSearch(request.keyword, request.scope, request.selected, request.quick)
        showResults = true
    }
    fun edit() {
        onCancel()
        showResults = false
        focus.clearFocus()
    }
    BackHandler(showResults) { edit() }
    LaunchedEffect(historyTrigger) {
        if (historyTrigger > 0 && keywordOverride.isNotBlank()) submit(keywordOverride)
    }
    Box(modifier.fillMaxWidth()) {
        savedContent.SaveableStateProvider(if (showResults) "results" else "form") {
            if (showResults) PlayerSearchResultsPane(state, onMore, onSourceMore, onCancel, onOpen,
                onRetry = { onSearch(submitted.keyword, submitted.scope, submitted.selected, submitted.quick) },
                modifier = Modifier.fillMaxSize(), onEdit = ::edit)
            else PlayerSearchForm(state.sources, form, onChange = { form = it }, onSubmit = { submit() },
                onRefresh = onRefresh, modifier = Modifier.fillMaxSize(), enabled = !state.loading && !state.opening,
                inlinePicker = true)
        }
    }
}
