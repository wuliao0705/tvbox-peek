package dev.yingzhou.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import dev.yingzhou.app.data.LoadState
import dev.yingzhou.app.ui.ErrorBlock
import dev.yingzhou.app.ui.LoadingBlock
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.appearance.pageAppearanceColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    vodId: String,
    onBack: () -> Unit,
    onPlay: (vodId: String, groupIndex: Int, episodeIndex: Int) -> Unit,
    vm: DetailViewModel = viewModel(),
) {
    val state by vm.state.collectAsState()
    val groups by vm.groups.collectAsState()
    val selected by vm.selectedGroup.collectAsState()
    val isFavorite by vm.isFavorite.collectAsState()

    LaunchedEffect(vodId) { vm.load(vodId) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                title = {
                    Text(
                        (state as? LoadState.Success<dev.yingzhou.app.data.Vod>)?.data?.vodName ?: "详情",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(dev.yingzhou.app.ui.appGlyph("arrow"), contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = vm::toggleFavorite) {
                        Icon(
                            if (isFavorite) dev.yingzhou.app.ui.appGlyph("heart-filled") else dev.yingzhou.app.ui.appGlyph("heart"),
                            contentDescription = if (isFavorite) "取消收藏" else "收藏",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val s = state) {
                is LoadState.Idle, is LoadState.Loading -> LoadingBlock("正在加载详情…")
                is LoadState.Failure -> ErrorBlock(s.message, s.detail, onRetry = { vm.load(vodId, true) })
                is LoadState.Success<dev.yingzhou.app.data.Vod> -> {
                    val vod = s.data
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Row {
                            Box(
                                Modifier
                                    .width(100.dp)
                                    .aspectRatio(0.68f)
                            ) {
                                if (vod.vodPic.isBlank()) {
                                    PosterPlaceholder(Modifier.fillMaxSize(), vod.vodName.take(4))
                                } else {
                                    AsyncImage(
                                        model = ImageRequest.Builder(
                                            androidx.compose.ui.platform.LocalContext.current
                                        ).data(vod.vodPic).crossfade(true).build(),
                                        contentDescription = vod.vodName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(10.dp)),
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    vod.vodName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(6.dp))
                                if (vod.typeName.isNotBlank()) {
                                    Text(
                                        vod.typeName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (vod.vodRemarks.isNotBlank()) {
                                    Text(
                                        vod.vodRemarks,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                val meta = listOf(vod.vodYear, vod.vodArea)
                                    .filter { it.isNotBlank() }.joinToString(" · ")
                                if (meta.isNotBlank()) {
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.height(10.dp))
                                val firstEp = groups.firstOrNull()?.episodes?.firstOrNull()
                                Button(
                                    onClick = { onPlay(vodId, selected, 0) },
                                    enabled = firstEp != null,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Icon(dev.yingzhou.app.ui.appGlyph("play"), contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (firstEp != null) "播放" else "无播放地址")
                                }
                            }
                        }

                        if (vod.vodContent.isNotBlank()) {
                            Spacer(Modifier.height(14.dp))
                            var expanded by remember(vodId) { mutableStateOf(false) }
                            Text("剧情简介", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                vod.vodContent,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (expanded) Int.MAX_VALUE else 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(if (expanded) "收起简介" else "查看完整简介")
                            }
                        }

                        if (groups.isNotEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                            Spacer(Modifier.height(12.dp))
                            Text("播放线路 · ${groups.size}", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                itemsIndexed(groups) { index, group ->
                                    FilterChip(
                                        selected = index == selected,
                                        onClick = { vm.selectGroup(index) },
                                        label = { Text(group.name) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        shape = RoundedCornerShape(8.dp),
                                        border = null,
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Text("选集", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(6.dp))
                            val episodes = groups.getOrNull(selected)?.episodes ?: emptyList()
                            Column(
                                Modifier
                                    .fillMaxWidth()
                            ) {
                                EpisodeGrid(
                                    episodes = episodes,
                                    onPick = { epIndex -> onPlay(vodId, selected, epIndex) },
                                )
                            }
                        } else {
                            Spacer(Modifier.height(16.dp))
                            Text(
                                "该条目不包含可播放地址（vod_play_url 为空）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeGrid(
    episodes: List<dev.yingzhou.app.data.Episode>,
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
                .clip(RoundedCornerShape(6.dp))
                .background(pageAppearanceColor(true, MaterialTheme.colorScheme.surfaceVariant))
                .heightIn(min = 48.dp)
                .semantics { contentDescription = ep.name }
                .clickable(enabled = ep.url.isNotBlank()) { onPick(index) }
                .padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ep.name,
                style = MaterialTheme.typography.bodySmall,
                color = if (ep.url.isBlank()) MaterialTheme.colorScheme.outline
                else MaterialTheme.colorScheme.onSurfaceVariant,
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
