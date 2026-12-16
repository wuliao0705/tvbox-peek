package dev.yingzhou.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.yingzhou.app.data.LoadState
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.appGlyph

/**
 * 独立详情页（豆瓣样式）：点影片先到这里——大图头图 + 海报标题评分 →
 * 立即/继续播放 + 线路/选集（紧随介绍，不埋在演员短评之后）→
 * 简介/演员/剧照/预告/短评/相关推荐。点选集才进播放器。
 * 与播放页共用 TitleDetailSection 分区，资料口径一致。
 */
@Composable
fun DetailScreen(
    vodId: String,
    onBack: () -> Unit,
    onPlay: (vodId: String, groupIndex: Int, episodeIndex: Int) -> Unit,
    vm: DetailViewModel = viewModel(),
    searchTarget: dev.yingzhou.app.ui.player.SourceSearchResult? = null,
) {
    val state by vm.state.collectAsState()
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val selectedEpisode by vm.selectedEpisode.collectAsState()
    val isFavorite by vm.isFavorite.collectAsState()
    val enriched by vm.detail.collectAsState()

    LaunchedEffect(vodId, searchTarget?.key) { vm.load(vodId, searchTarget = searchTarget) }

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            is LoadState.Idle, is LoadState.Loading -> LoadingBlock("正在加载详情…")
            is LoadState.Failure -> ErrorBlock(s.message, s.detail, onRetry = { vm.load(vodId, true, searchTarget) })
            is LoadState.Success<dev.yingzhou.app.data.Vod> -> {
                val vod = s.data
                val detail = enriched ?: TitleDetailRules.merge(vod, null, null)
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    item(key = "header") {
                        TitleDetailHeader(vod, detail) {
                            Row(
                                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                HeaderButton("arrow", "返回", onBack)
                                Spacer(Modifier.weight(1f))
                                HeaderButton(
                                    if (isFavorite) "heart-filled" else "heart",
                                    if (isFavorite) "取消收藏" else "收藏",
                                    vm::toggleFavorite,
                                )
                            }
                        }
                    }
                    item(key = "play") {
                        val episodes = groups.getOrNull(selected)?.episodes.orEmpty()
                        val resumeIndex = selectedEpisode.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))
                        val resumeEp = episodes.getOrNull(resumeIndex)
                        Button(
                            onClick = { onPlay(vodId, selected, resumeIndex) },
                            enabled = resumeEp != null,
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(appGlyph("play"), contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(when {
                                resumeEp == null -> "无播放地址"
                                resumeIndex > 0 -> "继续播放 · ${resumeEp.name}"
                                episodes.size > 1 -> "立即播放 · ${resumeEp.name}"
                                else -> "立即播放"
                            })
                        }
                    }
                    if (groups.isNotEmpty()) {
                        item(key = "groups") {
                            HorizontalDivider(
                                Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .3f),
                            )
                            DetailSectionTitle("播放线路 · ${groups.size}", "source")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                itemsIndexed(groups) { index, group ->
                                    val active = index == selected
                                    Box(
                                        Modifier.heightIn(min = 48.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(if (active) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f))
                                            .selectable(active, role = Role.RadioButton) { vm.selectGroup(index) }
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(group.name, style = MaterialTheme.typography.labelLarge,
                                            fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold
                                                else androidx.compose.ui.text.font.FontWeight.Medium,
                                            color = if (active) MaterialTheme.colorScheme.surface
                                                else MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        item(key = "episodes") {
                            val episodes = groups.getOrNull(selected)?.episodes ?: emptyList()
                            DetailSectionTitle("选集 · 共 ${episodes.size} 集", "list")
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                EpisodeGrid(
                                    episodes = episodes,
                                    selectedIndex = selectedEpisode,
                                    onPick = { epIndex -> onPlay(vodId, selected, epIndex) },
                                )
                            }
                        }
                    } else {
                        item(key = "no-play") {
                            Text(
                                "该条目不包含可播放地址（vod_play_url 为空）",
                                Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    item(key = "sections") { TitleDetailSections(detail) }
                }
            }
        }
        if (state !is LoadState.Success<*>) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeaderButton("arrow", "返回", onBack)
            }
        }
    }
}

@Composable
private fun HeaderButton(glyph: String, description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(40.dp).clip(CircleShape)
            .background(Color.Black.copy(alpha = .32f)),
    ) {
        Icon(appGlyph(glyph), contentDescription = description, tint = Color.White)
    }
}

@Composable
private fun EpisodeGrid(
    episodes: List<dev.yingzhou.app.data.Episode>,
    selectedIndex: Int,
    onPick: (Int) -> Unit,
) {
    if (episodes.isEmpty()) {
        Text("没有剧集", style = MaterialTheme.typography.bodySmall)
        return
    }
    LazyVerticalGridCompat(
        count = episodes.size,
        contentPadding = PaddingValues(0.dp),
    ) { index ->
        val ep = episodes[index]
        Box(
            Modifier
                .padding(2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (index == selectedIndex) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f)
                )
                .heightIn(min = 48.dp)
                .semantics { contentDescription = ep.name }
                .clickable(enabled = ep.url.isNotBlank()) { onPick(index) }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ep.name,
                style = MaterialTheme.typography.bodySmall,
                color = when {
                    ep.url.isBlank() -> MaterialTheme.colorScheme.outline
                    index == selectedIndex -> MaterialTheme.colorScheme.surface
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

/** 简单的三列网格（用 Row 拼，避免嵌套滚动冲突）。 */
@Composable
private fun LazyVerticalGridCompat(
    count: Int,
    contentPadding: PaddingValues,
    cell: @Composable (Int) -> Unit,
) {
    val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f) 2 else 3
    Column(Modifier.fillMaxWidth().padding(contentPadding)) {
        var i = 0
        while (i < count) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until columns) {
                    val index = i + c
                    if (index < count) {
                        Box(Modifier.weight(1f)) { cell(index) }
                    } else {
                        Box(Modifier.weight(1f)) {}
                    }
                }
            }
            i += columns
        }
    }
}
