package dev.yingzhou.app.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem

/** Place in the bounded area BELOW a 16:9 video. Details and episodes are inline. */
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
    onSearchSourceMore: (String) -> Unit = {},
    onCancelSearch: () -> Unit = {},
    onOpenSearchResult: (SourceSearchResult) -> Unit = {},
    onRefreshSearchSources: () -> Unit = {},
    showDanmaku: Boolean = true, onToggleDanmaku: () -> Unit = {},
) {
    // 详情补齐（豆瓣/TMDB）与播放并行加载，失败静默降级为站点数据，不挡选集播放。
    val detail = dev.yingzhou.app.ui.detail.rememberTitleDetail(item.vod, "${item.sourceId}\u0000${item.vodId}")
    var tab by rememberSaveable(item.sourceId, item.vodId) { mutableIntStateOf(0) }
    var pane by rememberSaveable(item.sourceId, item.vodId) { mutableStateOf("info") }
    var person by remember(item.sourceId, item.vodId) {
        mutableStateOf<dev.yingzhou.app.recommendation.CastMember?>(null)
    }
    val searchContent = rememberSaveableStateHolder()
    BackHandler(person != null) { person = null }
    BackHandler(person == null && pane != "info") { pane = "info" }
    val openPerson: (dev.yingzhou.app.recommendation.CastMember) -> Unit = { person = it }
    val searchTitle: (String) -> Unit = { title ->
        person = null; pane = "info"; tab = 2
        onSearch(title, PlayerSearchScope.ALL, emptySet(), false)
    }
    Surface(modifier, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
        val currentPerson = person
        if (currentPerson != null) {
            dev.yingzhou.app.ui.detail.PersonDetailOverlay(
                member = currentPerson, currentTitle = item.vod.vodName,
                onSearchTitle = searchTitle, onBack = { person = null })
        } else when (pane) {
            "details" -> PlayerDescription(item.vod, detail, onClose = { pane = "info" },
                onPerson = openPerson, modifier = Modifier.fillMaxSize())
            "episodes" -> PlayerEpisodePanel(item.groups, selectedGroup, selectedEpisode,
                onSelect = { group, episode -> onSelect(group, episode) },
                onClose = { pane = "info" }, modifier = Modifier.fillMaxSize())
            else -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp)) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                        PaneTab("简介", tab == 0) { tab = 0 }
                        PaneTab("推荐", tab == 1) { tab = 1 }
                        PaneTab("搜索", tab == 2) { tab = 2 }
                        PaneTab("评论", tab == 3) { tab = 3 }
                    }
                    IconButton(onClick = { pane = "details" }) {
                        Icon(dev.yingzhou.app.ui.appGlyph("info"), "查看完整详情",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconToggleButton(checked = showDanmaku, onCheckedChange = { onToggleDanmaku() }) {
                        Icon(if (showDanmaku) dev.yingzhou.app.ui.appGlyph("danmaku") else dev.yingzhou.app.ui.appGlyph("danmaku-off"),
                            if (showDanmaku) "关闭弹幕" else "开启弹幕",
                            tint = if (showDanmaku) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onToggleFavorite) {
                        Icon(if (isFavorite) dev.yingzhou.app.ui.appGlyph("favorite-filled") else dev.yingzhou.app.ui.appGlyph("favorite"),
                            contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                if (tab == 0) PlayerOverview(item, detail, selectedGroup, selectedEpisode, onSelect,
                    onAllEpisodes = { pane = "episodes" },
                    onSearchTitle = searchTitle, onPerson = openPerson,
                    modifier = Modifier.weight(1f))
                else if (tab == 1) PlayerRecommendationGrid(recommendations, recommendationOpening,
                    onRetryRecommendations, onOpenRecommendation, Modifier.weight(1f), onLoadMoreRecommendations)
                else if (tab == 3) androidx.compose.foundation.lazy.LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
                    item(key = "comments") {
                        dev.yingzhou.app.ui.detail.DetailCommentsSection(detail, showEmpty = true)
                    }
                }
                else Box(Modifier.weight(1f).fillMaxWidth()) {
                    searchContent.SaveableStateProvider("player-search") {
                        PlayerSearchPane(search, onSearch, onSearchMore, onSearchSourceMore, onCancelSearch,
                            onOpenSearchResult, onRefreshSearchSources, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun PaneTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.widthIn(min = 56.dp).heightIn(min = 48.dp)
        .selectable(selected, role = Role.Tab, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, Modifier.padding(horizontal = 12.dp, vertical = 14.dp), style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.Bold
                else androidx.compose.ui.text.font.FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (selected) Spacer(Modifier.align(Alignment.BottomCenter).width(26.dp).height(3.5.dp)
            .background(dev.yingzhou.app.ui.yzAccentBrush(
                MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary),
                androidx.compose.foundation.shape.RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip)))
    }
}
