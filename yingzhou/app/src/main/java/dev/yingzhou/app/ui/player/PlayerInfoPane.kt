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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem

/**
 * 播放下半区（优化41 重做）：单流滚动，不再有选集/推荐/搜索
 * 三页签，也不再有独立行动条——正在播放、收藏、找片源全部并入
 * PlayerOverview 头部一处说清（旧版行动条与横幅/本集卡三处
 * 重复集名）。顺序：头部（标题/评分/简介/行动钮）→ 选集
 * （线路行并入）→ 演职/详情 → 推荐货架。搜索与全部选集是
 * 覆盖层；弹幕开关只在功能面板四宫格一处，本区不重复放。
 */
@Composable
fun PlayerInfoPane(
    item: PlaybackItem,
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
    // 详情补齐（豆瓣/TMDB）与播放并行加载，失败静默降级为站点数据，不挡选集播放。
    val detail = dev.yingzhou.app.ui.detail.rememberTitleDetail(item.vod, "${item.sourceId}\u0000${item.vodId}")
    var pane by rememberSaveable(item.sourceId, item.vodId) { mutableStateOf("info") }
    var person by remember(item.sourceId, item.vodId) {
        mutableStateOf<dev.yingzhou.app.recommendation.CastMember?>(null)
    }
    val searchContent = rememberSaveableStateHolder()
    BackHandler(person != null) { person = null }
    BackHandler(person == null && pane != "info") { pane = "info" }
    val openPerson: (dev.yingzhou.app.recommendation.CastMember) -> Unit = { person = it }
    val searchTitle: (String) -> Unit = { title ->
        person = null; pane = "search"
        onSearch(title, PlayerSearchScope.ALL, emptySet(), false)
    }
    Surface(modifier, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
        val currentPerson = person
        if (currentPerson != null) {
            dev.yingzhou.app.ui.detail.PersonDetailOverlay(
                member = currentPerson, currentTitle = item.vod.vodName,
                onSearchTitle = searchTitle, onBack = { person = null })
        } else when (pane) {
            "episodes" -> PlayerEpisodePanel(item.groups, selectedGroup, selectedEpisode,
                onSelect = { group, episode -> onSelect(group, episode) },
                onClose = { pane = "info" }, modifier = Modifier.fillMaxSize(),
                form = dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring.formFor(
                    item.vod.typeName, item.vod.vodClass, item.vod.contentType,
                    item.vod.vodRemarks, item.sourceKind))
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
            else -> PlayerOverview(item, detail, selectedGroup, selectedEpisode, onSelect,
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
