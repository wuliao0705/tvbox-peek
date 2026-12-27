package dev.yingzhou.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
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
    val rewriteNotice by vm.rewriteNotice.collectAsState()
    val form by vm.form.collectAsState()
    // back 同时承担「改关键词」：表单状态留在 VM 里，回去即回填。
    val back = { vm.leaveResults(); onBack() }
    BackHandler(onBack = back)
    // 顶栏只留返回：关键词在正文搜索框、计数在正文状态行，各出现一次，
    // 顶栏不再叠「搜索结果」标题与正文重复抢层级。
    Scaffold(
        // 顶部只垫一次：页头/TopAppBar 自带状态栏安全区，Scaffold 不再叠一层空区（哥哥 2026-12-26）。
        contentWindowInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),containerColor = Color.Transparent, topBar = {
        MediaTopBar("", back)
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchResultsBody(state, vm.engine::searchMore, vm.engine::searchSourcesMore,
                vm::cancelSearch, onOpen = { result ->
                    if (onOpenSourceResult != null) onOpenSourceResult(result) else onOpenDetail(result.vod)
                }, onRetry = vm::retrySearch, modifier = Modifier.weight(1f),
                wallpaperThrough = true,
                rewriteNotice = rewriteNotice,
                alwaysShowSourceRail = true,
                currentKeyword = form.keyword,
                onResubmit = { word -> vm.submitSearch(word) })
        }
    }
}

