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
    val rewriteNotice by vm.rewriteNotice.collectAsState()
    // back 同时承担「改关键词」：表单状态留在 VM 里，回去即回填。
    val back = { vm.leaveResults(); onBack() }
    BackHandler(onBack = back)
    // 顶栏只留返回：关键词在正文搜索框、计数在正文状态行，各出现一次，
    // 顶栏不再叠「搜索结果」标题与正文重复抢层级。
    Scaffold(containerColor = Color.Transparent, topBar = {
        MediaTopBar("", back)
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SearchResultsBody(state, vm.engine::searchMore, vm.engine::searchSourcesMore,
                vm::cancelSearch, onOpen = { result ->
                    if (onOpenSourceResult != null) onOpenSourceResult(result) else onOpenDetail(result.vod)
                }, onRetry = vm::retrySearch, modifier = Modifier.weight(1f),
                wallpaperThrough = true,
                rewriteNotice = rewriteNotice,
                onResubmit = { word -> vm.submitSearch(word) })
            // 扩展点：插件搜索源（search_source）按关键词真调用分组
            // 渲染；无启用插件声明时零渲染，启停即时增删。
            dev.yingzhou.app.ui.plugin.PluginSearchSources(state.keyword)
        }
    }
}

