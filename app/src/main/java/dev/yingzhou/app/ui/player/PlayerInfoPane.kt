package dev.yingzhou.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.recommendation.EnrichedTitleDetail

/**
 * 播放下半区宿主：按设置「播放界面样式」分一式/二式两支呈现，
 * 播放器、进度、当前线路/集都在本区之上（VideoPlayerPage 同一份
 * 状态），切样式只换本区长相，不重建播放器、不调选集、不 seek，
 * 进度与选集原样保留（选择经 preservedSelection 只做越界钳制）。
 *
 * - 一式（沉浸）：[PlayerOverview] 单流滚动，找片源是覆盖层。
 * - 二式（页签）：[PlayerTabbedPane] 简介/推荐/搜索/资料四页签，
 *   搜索整页嵌入页签，下方播放源+选集与一式同一组件。
 *
 * 全部选集屏与人物页两式共用同一覆盖层。样式在进页时读、回前台
 * （ON_RESUME）重读：在设置里切完样式返回播放页即换新样式，
 * 不用退出重进，更不用停播。
 */
@Composable
fun PlayerInfoPane(
    item: PlaybackItem,
    // 优化59 路C：详情补齐由播放页上提共用（横屏徽章行与下半区
    // 同一份豆瓣/TMDB 数据），本区不再单独 enrich 一遍。
    detail: EnrichedTitleDetail,
    selectedGroup: Int,
    selectedEpisode: Int,
    onSelect: (Int, Int) -> Unit,
    onOpenRecommendation: (Vod) -> Unit,
    recommendations: PlayerRecommendations = PlayerRecommendations(),
    onRetryRecommendations: () -> Unit = {},
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    modifier: Modifier = Modifier,
    recommendationOpening: Boolean = false,
    onLoadMoreRecommendations: () -> Unit = {},
    search: PlayerSearchState = PlayerSearchState(),
    onSearch: (String, PlayerSearchScope, Set<String>, Boolean) -> Unit = { _, _, _, _ -> },
    onSearchMore: () -> Unit = {},
    onSearchSourceMore: (List<String>) -> Unit = {},
    onCancelSearch: () -> Unit = {},
    onOpenSearchResult: (SourceSearchResult) -> Unit = {},
    onRefreshSearchSources: () -> Unit = {},
    onOpenDetail: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val styleStore = remember(context) { PlayerInterfaceStyleStore(context) }
    var style by remember(styleStore) { mutableStateOf(styleStore.read()) }
    // 设置里切样式后返回（播放页在返回栈里未销毁）也要生效：
    // 回前台重读落盘值，只换下半区分支，播放进度/选集不动。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, styleStore) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) style = styleStore.read()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // 两式共用同一份选择：只钳越界，绝不因样式重置线路/集。
    val selection = PlayerInterfaceStyleRules.preservedSelection(
        group = selectedGroup,
        episode = selectedEpisode,
        episodeCounts = item.groups.map { it.episodes.size },
    )
    var pane by rememberSaveable(item.sourceId, item.vodId) { mutableStateOf("info") }
    var tabName by rememberSaveable(item.sourceId, item.vodId) {
        mutableStateOf(PlayerStyleTwoTab.OVERVIEW.name)
    }
    val tab = PlayerInterfaceStyleRules.resolveTab(tabName)
    var person by remember(item.sourceId, item.vodId) {
        mutableStateOf<dev.yingzhou.app.recommendation.CastMember?>(null)
    }
    val searchContent = rememberSaveableStateHolder()
    BackHandler(person != null) { person = null }
    BackHandler(person == null && pane == "episodes") { pane = "info" }
    BackHandler(
        person == null && pane != "episodes" &&
            style == PlayerInterfaceStyle.IMMERSIVE && pane != "info",
    ) { pane = "info" }
    // 二式非简介页签返回先回简介页签；搜索页签内结果态的返回由
    // PlayerSearchPane 自己先接（后注册优先，与一式覆盖层同口径）。
    BackHandler(
        person == null && pane != "episodes" &&
            style == PlayerInterfaceStyle.TABBED && tab != PlayerStyleTwoTab.OVERVIEW,
    ) { tabName = PlayerStyleTwoTab.OVERVIEW.name }
    val openPerson: (dev.yingzhou.app.recommendation.CastMember) -> Unit = { person = it }
    val searchTitle: (String) -> Unit = { title ->
        person = null
        // 一式进找片源覆盖层，二式切到搜索页签，搜索动作同一条。
        if (style == PlayerInterfaceStyle.TABBED) {
            tabName = PlayerStyleTwoTab.SEARCH.name
        } else {
            pane = "search"
        }
        onSearch(title, PlayerSearchScope.ALL, emptySet(), false)
    }
    Surface(modifier, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
        val currentPerson = person
        if (currentPerson != null) {
            dev.yingzhou.app.ui.detail.PersonDetailOverlay(
                member = currentPerson, currentTitle = item.vod.vodName,
                onSearchTitle = searchTitle, onBack = { person = null })
        } else if (pane == "episodes") {
            // 全部选集新界面（施工59 路B）：下半区「全部选集」直达
            // 列表/宫格屏，返回回下半区；点集同一 onSelect 起播。
            // 两式共用，选集状态同一份。
            dev.yingzhou.app.ui.selection.AllEpisodesScreen(
                item.groups, selection.group, selection.episode,
                onSelect = { group, episode -> onSelect(group, episode) },
                onBack = { pane = "info" }, modifier = Modifier.fillMaxSize(),
                title = item.vod.vodName,
                remarks = item.vod.vodRemarks,
                posterUrl = item.vod.vodBackdrop.ifBlank { item.vod.vodPic })
        } else if (style == PlayerInterfaceStyle.TABBED) {
            PlayerTabbedPane(
                item = item, detail = detail,
                group = selection.group, episode = selection.episode,
                onSelect = onSelect,
                onAllEpisodes = { pane = "episodes" },
                tab = tab, onTabChange = { tabName = it.name },
                onSearchTitle = searchTitle,
                onPerson = openPerson,
                recommendations = recommendations,
                recommendationOpening = recommendationOpening,
                onRetryRecommendations = onRetryRecommendations,
                onLoadMoreRecommendations = onLoadMoreRecommendations,
                onOpenRecommendation = onOpenRecommendation,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onOpenDetail = onOpenDetail,
                search = search, onSearch = onSearch,
                onSearchMore = onSearchMore,
                onSearchSourceMore = onSearchSourceMore,
                onCancelSearch = onCancelSearch,
                onOpenSearchResult = onOpenSearchResult,
                onRefreshSearchSources = onRefreshSearchSources,
                searchStateHolder = searchContent,
                modifier = Modifier.fillMaxSize(),
            )
        } else when (pane) {
            "search" -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth()
                    .padding(start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("找片源", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                    IconButton(onClick = { pane = "info" }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭搜索",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    searchContent.SaveableStateProvider("player-search") {
                        PlayerSearchPane(search, onSearch, onSearchMore, onSearchSourceMore, onCancelSearch,
                            onOpenSearchResult, onRefreshSearchSources, Modifier.fillMaxSize())
                    }
                }
            }
            else -> PlayerOverview(item, detail, selection.group, selection.episode, onSelect,
                onAllEpisodes = { pane = "episodes" },
                onSearchTitle = searchTitle,
                onPerson = openPerson,
                recommendations = recommendations,
                recommendationOpening = recommendationOpening,
                onRetryRecommendations = onRetryRecommendations,
                onLoadMoreRecommendations = onLoadMoreRecommendations,
                onOpenRecommendation = onOpenRecommendation,
                isFavorite = isFavorite,
                onToggleFavorite = onToggleFavorite,
                onSearchClick = { pane = "search" },
                onOpenDetail = onOpenDetail,
                modifier = Modifier.fillMaxSize())
        }
    }
}
