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
import androidx.compose.runtime.setValue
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
    onSearchTitle: (String) -> Unit = {},
    vm: DetailViewModel = viewModel(),
    searchTarget: dev.yingzhou.app.ui.player.SourceSearchResult? = null,
) {
    val state by vm.state.collectAsState()
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val selectedEpisode by vm.selectedEpisode.collectAsState()
    val isFavorite by vm.isFavorite.collectAsState()
    val enriched by vm.detail.collectAsState()
    val resume by vm.resume.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showTmdb by androidx.compose.runtime.remember(vodId) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val tmdbConfigured = androidx.compose.runtime.remember(context) {
        dev.yingzhou.app.recommendation.DiscoverPreferences(
            context.applicationContext).read().tmdbActive
    }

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
                                // 顶部只留返回 + 搜同名（换源找片）；收藏/分享在播放行，不重复堆。
                                HeaderButton("search", "搜同名影片", { onSearchTitle(vod.vodName) })
                            }
                        }
                    }
                    item(key = "play") {
                        val episodes = groups.getOrNull(selected)?.episodes.orEmpty()
                        val resumeIndex = resume?.episodeIndex
                            ?: dev.yingzhou.app.player.PlaybackChainRules.nearestPlayable(
                                episodes.map { it.url }, selectedEpisode)
                        val resumeEp = resumeIndex?.let { episodes.getOrNull(it) }
                        // 主动作播放 + 次动作收藏并排带标签：收藏不再只藏在头图小图标里。
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = { resumeIndex?.let { onPlay(vodId, selected, it) } },
                                enabled = resumeEp != null,
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(appGlyph("play"), contentDescription = null,
                                    modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(when {
                                    resumeEp == null -> "无播放地址"
                                    resume?.continuing == true ->
                                        "继续播放 · ${resumeEp.name} ${dev.yingzhou.app.player.PlaybackChainRules.clock(resume?.positionMs ?: 0L)}"
                                    resume?.finishedAdvance == true -> "播放下一集 · ${resumeEp.name}"
                                    episodes.size > 1 -> "立即播放 · ${resumeEp.name}"
                                    else -> "立即播放"
                                }, maxLines = 1)
                            }
                            androidx.compose.material3.FilledTonalButton(
                                onClick = vm::toggleFavorite,
                                modifier = Modifier.heightIn(min = 52.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                Icon(appGlyph(if (isFavorite) "heart-filled" else "heart"),
                                    contentDescription = null, modifier = Modifier.size(20.dp),
                                    tint = if (isFavorite) MaterialTheme.colorScheme.primary
                                           else MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.width(6.dp))
                                Text(if (isFavorite) "已收藏" else "收藏")
                            }
                            androidx.compose.material3.FilledTonalIconButton(
                                onClick = {
                                    val text = listOf(vod.vodName, vod.vodRemarks, vod.typeName)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                                        .setType("text/plain")
                                        .putExtra(android.content.Intent.EXTRA_SUBJECT, vod.vodName)
                                        .putExtra(android.content.Intent.EXTRA_TEXT, text)
                                    runCatching {
                                        context.startActivity(
                                            android.content.Intent.createChooser(send, "分享影片"))
                                    }
                                },
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(appGlyph("share"), contentDescription = "分享影片",
                                    modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                    item(key = "tmdb-entry") {
                        // TMDB 功能键：明确常驻入口，按进去是 TMDB 详情子页
                        // （大图/季集/演职/人物）；未匹配/未配置也打开说明，不藏键。
                        val entryState = TitleDetailRules.tmdbEntryState(detail, tmdbConfigured)
                        val tmdbScore = detail.ratings.firstOrNull { it.source == "TMDB" }?.score
                        androidx.compose.material3.OutlinedButton(
                            onClick = { showTmdb = true },
                            modifier = Modifier.fillMaxWidth()
                                .padding(horizontal = 16.dp).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(appGlyph("film"), contentDescription = null,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(TitleDetailRules.tmdbEntryLabel(entryState, tmdbScore),
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            Icon(appGlyph("next"), contentDescription = null,
                                modifier = Modifier.size(16.dp))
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
                                itemsIndexed(groups, key = { index, group -> index.toString() + "|" + group.name }) { index, group ->
                                    val active = index == selected
                                    Box(
                                        Modifier.heightIn(min = 40.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (active) MaterialTheme.colorScheme.onSurface
                                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f))
                                            .selectable(active, role = Role.RadioButton) { vm.selectGroup(index) }
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("${group.name} · ${group.episodes.size}集",
                                            style = MaterialTheme.typography.labelLarge,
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
                            EpisodeWindow(
                                episodes = episodes,
                                selectedIndex = selectedEpisode,
                                groupKey = selected,
                                onPick = { epIndex -> onPlay(vodId, selected, epIndex) },
                            )
                        }
                    } else {
                        item(key = "no-play") {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                dev.yingzhou.app.ui.InlineEmptyState(
                                    "该条目没有可播放地址",
                                    "数据源未返回播放线路（vod_play_url 为空），可重试或换一条线路/站源。",
                                    icon = appGlyph("cloud-off"),
                                    actionLabel = "重新加载",
                                    onAction = { vm.load(vodId, true, searchTarget) },
                                )
                            }
                        }
                    }
                    item(key = "sections") { TitleDetailSections(detail, onSearchTitle) }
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
        val successVod = (state as? LoadState.Success<dev.yingzhou.app.data.Vod>)?.data
        if (showTmdb && successVod != null) {
            val episodes = groups.getOrNull(selected)?.episodes.orEmpty()
            val playIndex = resume?.episodeIndex
                ?: dev.yingzhou.app.player.PlaybackChainRules.nearestPlayable(
                    episodes.map { it.url }, selectedEpisode)
            TmdbDetailOverlay(
                vod = successVod,
                detail = enriched ?: TitleDetailRules.merge(successVod, null, null),
                tmdbConfigured = tmdbConfigured,
                isFavorite = isFavorite,
                onToggleFavorite = vm::toggleFavorite,
                onPlay = {
                    showTmdb = false
                    playIndex?.let { onPlay(vodId, selected, it) }
                },
                onSearchTitle = { showTmdb = false; onSearchTitle(it) },
                onBack = { showTmdb = false },
            )
        }
    }
}

@Composable
private fun HeaderButton(glyph: String, description: String, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(48.dp).clip(CircleShape)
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
        dev.yingzhou.app.ui.InlineEmptyState(
            "这条线路没有剧集", "换一条播放线路试试。", icon = appGlyph("list"))
        return
    }
    val maxLabel = episodes.maxOfOrNull { it.name.length } ?: 0
    val columns = when {
        maxLabel <= 6 -> 6
        maxLabel <= 10 -> 4
        else -> 3
    }
    LazyVerticalGridCompat(
        count = episodes.size,
        columns = columns,
        contentPadding = PaddingValues(0.dp),
    ) { index ->
        val ep = episodes[index]
        Box(
            Modifier
                .padding(1.5.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (index == selectedIndex) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f)
                )
                .heightIn(min = 40.dp)
                .semantics { contentDescription = ep.name }
                .clickable(enabled = ep.url.isNotBlank()) { onPick(index) }
                .padding(horizontal = 4.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ep.name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = when {
                    ep.url.isBlank() -> MaterialTheme.colorScheme.outline
                    index == selectedIndex -> MaterialTheme.colorScheme.surface
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

/** 紧凑网格（用 Row 拼，避免嵌套滚动冲突；短集名六列，大字号退四列）。 */
@Composable
private fun LazyVerticalGridCompat(
    count: Int,
    columns: Int,
    contentPadding: PaddingValues,
    cell: @Composable (Int) -> Unit,
) {
    // 紧凑选集：列数按集名长度定，大字号退一档防截断。
    val columns = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.4f)
        (columns - 1).coerceAtLeast(3) else columns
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

/**
 * 长剧选集分段：超过 90 集时按 90 集一段只渲染当前段（默认含续播集的那段），
 * 段签可点切换；短剧直接全量网格。避免上千集全量拼 Row 卡顿。
 */
@Composable
private fun EpisodeWindow(
    episodes: List<dev.yingzhou.app.data.Episode>,
    selectedIndex: Int,
    groupKey: Int,
    onPick: (Int) -> Unit,
) {
    val pageSize = 90
    if (episodes.size <= pageSize) {
        Box(Modifier.padding(horizontal = 16.dp)) {
            EpisodeGrid(episodes, selectedIndex, onPick)
        }
        return
    }
    var page by androidx.compose.runtime.remember(groupKey, episodes.size) {
        androidx.compose.runtime.mutableIntStateOf(
            (selectedIndex.coerceIn(0, episodes.lastIndex)) / pageSize)
    }
    val pages = (episodes.size + pageSize - 1) / pageSize
    val safePage = page.coerceIn(0, pages - 1)
    Column {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(pages, key = { it }) { index ->
                val start = index * pageSize + 1
                val end = minOf(episodes.size, (index + 1) * pageSize)
                val active = index == safePage
                Box(
                    Modifier.heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .selectable(active, role = Role.RadioButton) { page = index },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$start–$end", style = MaterialTheme.typography.labelMedium,
                            color = if (active) MaterialTheme.colorScheme.surface
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.padding(horizontal = 16.dp)) {
            val from = safePage * pageSize
            val slice = episodes.subList(from, minOf(episodes.size, from + pageSize))
            EpisodeGrid(
                episodes = slice,
                selectedIndex = selectedIndex - from,
                onPick = { onPick(from + it) },
            )
        }
    }
}
