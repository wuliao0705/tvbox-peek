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
    // back 同时承担「改关键词」：表单状态留在 VM 里，回去即回填。
    val back = { vm.leaveResults(); onBack() }
    BackHandler(onBack = back)
    // 顶栏只做导航，关键词大标题在正文头部，避免同一词出现两次。
    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar("搜索结果", back) {
            MediaAction(dev.yingzhou.app.ui.appGlyph("edit"), "修改关键词和来源", onClick = back)
        }
    }) { padding ->
        SearchResultsBody(state, vm.engine::searchMore, vm.engine::searchSourceMore,
            vm::cancelSearch, onOpen = { result ->
                if (onOpenSourceResult != null) onOpenSourceResult(result) else onOpenDetail(result.vod)
            }, onRetry = vm::retrySearch, modifier = Modifier.fillMaxSize().padding(padding),
            onEdit = back, wallpaperThrough = true)
    }
}

