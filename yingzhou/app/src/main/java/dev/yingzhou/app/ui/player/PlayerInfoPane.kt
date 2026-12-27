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
import dev.yingzhou.app.recommendation.EnrichedTitleDetail

/**
 * 播放下半区宿主：唯一沉浸样式（哥哥 2026-12-26 定，另一种
 * 页签式与样式切换功能已删，存量页签式偏好强制沉浸）。
 * [PlayerOverview] 单流滚动，找片源是覆盖层；播放器、进度、
 * 当前线路/集都在本区之上（VideoPlayerPage 同一份状态）。
 * 全部选集屏与人物页共用同一覆盖层。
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
    // 与播放页选集弹层共用同一份 TMDB 单集资料（播放页层拉取），
    // 下半区选集卡/全部选集/弹层三处同图同简介，不各拉一份。
    episodeInfos: dev.yingzhou.app.ui.detail.TmdbEpisodeInfos =
        dev.yingzhou.app.ui.detail.TmdbEpisodeInfos(),
) {
    // 选择只钳越界，绝不重置线路/集。
    val selection = PlayerInterfaceStyleRules.preservedSelection(
        group = selectedGroup,
        episode = selectedEpisode,
        episodeCounts = item.groups.map { it.episodes.size },
    )
    var pane by rememberSaveable(item.sourceId, item.vodId) { mutableStateOf("info") }
    var person by remember(item.sourceId, item.vodId) {
        mutableStateOf<dev.yingzhou.app.recommendation.CastMember?>(null)
    }
    val searchContent = rememberSaveableStateHolder()
    BackHandler(person != null) { person = null }
    BackHandler(person == null && pane == "episodes") { pane = "info" }
    BackHandler(
        person == null && pane != "episodes" && pane != "info",
    ) { pane = "info" }
    val openPerson: (dev.yingzhou.app.recommendation.CastMember) -> Unit = { person = it }
    val searchTitle: (String) -> Unit = { title ->
        person = null
        pane = "search"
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
            dev.yingzhou.app.ui.selection.AllEpisodesScreen(
                item.groups, selection.group, selection.episode,
                onSelect = { group, episode -> onSelect(group, episode) },
                onBack = { pane = "info" }, modifier = Modifier.fillMaxSize(),
                title = item.vod.vodName,
                remarks = item.vod.vodRemarks,
                posterUrl = item.vod.vodBackdrop.ifBlank { item.vod.vodPic },
                infos = episodeInfos.infos,
                infoNote = episodeInfos.note)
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
                episodeInfos = episodeInfos,
                modifier = Modifier.fillMaxSize())
        }
    }
}
