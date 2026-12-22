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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem

/**
 * 播放下半区（重设计）：与详情同一骨架的单流滚动，不再有
 * 选集/推荐/搜索三页签。顺序：行动条（正在播放+收藏/搜索）→
 * 标题元信息 → 本集卡 → 线路 → 选集集卡 → 详情区块 → 推荐货架。
 * 搜索是图标入口打开的覆盖层；弹幕开关只在视频顶栏一处，
 * 本区不再重复放弹幕键与 ⓘ 详情键（详情区块就在滚动流里）。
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
                onClose = { pane = "info" }, modifier = Modifier.fillMaxSize())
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
            else -> Column(Modifier.fillMaxSize()) {
                // 行动条：正在播放集名 + 收藏/找片源。标题本体在下方
                // 骨架头图里，这里不重复大标题。
                Row(Modifier.fillMaxWidth()
                    .padding(start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp, top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val episodeName = item.groups.getOrNull(selectedGroup)
                        ?.episodes?.getOrNull(selectedEpisode)?.name.orEmpty()
                    Text(
                        if (episodeName.isNotBlank()) "正在播放 · $episodeName" else "正在播放",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = onToggleFavorite) {
                        Icon(if (isFavorite) dev.yingzhou.app.ui.appGlyph("favorite-filled")
                            else dev.yingzhou.app.ui.appGlyph("favorite"),
                            contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { pane = "search" }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("search"), "找片源",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                PlayerOverview(item, detail, selectedGroup, selectedEpisode, onSelect,
                    onAllEpisodes = { pane = "episodes" },
                    onSearchTitle = searchTitle,
                    onPerson = openPerson,
                    recommendations = recommendations,
                    recommendationOpening = recommendationOpening,
                    onRetryRecommendations = onRetryRecommendations,
                    onLoadMoreRecommendations = onLoadMoreRecommendations,
                    onOpenRecommendation = onOpenRecommendation,
                    modifier = Modifier.weight(1f))
            }
        }
    }
}
