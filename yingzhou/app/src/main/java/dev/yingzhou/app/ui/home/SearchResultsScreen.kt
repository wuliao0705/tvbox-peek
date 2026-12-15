package dev.yingzhou.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import dev.yingzhou.app.ui.search.SearchResultsBody
import dev.yingzhou.app.ui.medialist.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.player.*

/** A destination in its own right. The navigation root supplies the same VM as SearchScreen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchResultsScreen(
    vm: GlobalSearchViewModel,
    onBack: () -> Unit,
    onOpenDetail: (Vod) -> Unit = {},
    onOpenSourceResult: ((SourceSearchResult) -> Unit)? = null,
) {
    val state by vm.state.collectAsState()
    val back = { vm.leaveResults(); onBack() }
    BackHandler(onBack = back)
    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar(state.keyword.ifBlank { "搜索结果" }, back) {
            MediaAction(dev.yingzhou.app.ui.appGlyph("edit"), "修改关键词", onClick = back)
        }
    }) { padding ->
        SearchResultsBody(state, vm.engine::searchMore, vm.engine::searchSourceMore,
            vm::cancelSearch, onOpen = { result ->
                SearchPlaybackTarget.offer(result)
                if (onOpenSourceResult != null) onOpenSourceResult(result) else onOpenDetail(result.vod)
            }, onRetry = vm::retrySearch, modifier = Modifier.fillMaxSize().padding(padding), wallpaperThrough = true)
    }
}

