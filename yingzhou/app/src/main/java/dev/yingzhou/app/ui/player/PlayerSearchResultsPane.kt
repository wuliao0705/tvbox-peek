package dev.yingzhou.app.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.yingzhou.app.ui.search.SearchResultsBody

/** Stateless result page body; works with the standalone VM or the existing playback owner. */
@Composable
fun PlayerSearchResultsPane(
    state: PlayerSearchState,
    onMore: () -> Unit,
    onSourceMore: (List<String>) -> Unit,
    onCancel: () -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null,
) = SearchResultsBody(state, onMore, onSourceMore, onCancel, onOpen, onRetry, modifier, onEdit)

@Composable
fun SearchResultsContent(
    state: PlayerSearchState,
    onMore: () -> Unit,
    onSourceMore: (List<String>) -> Unit,
    onCancel: () -> Unit,
    onOpen: (SourceSearchResult) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) = PlayerSearchResultsPane(state, onMore, onSourceMore, onCancel, onOpen, onRetry, modifier)
