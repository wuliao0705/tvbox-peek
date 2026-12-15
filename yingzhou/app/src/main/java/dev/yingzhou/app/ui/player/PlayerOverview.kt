package dev.yingzhou.app.ui.player

import android.text.Html
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import dev.yingzhou.app.ui.selection.episodeDisplayLabel
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem

internal fun descriptionText(raw: String): String = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()

@Composable
internal fun PlayerOverview(item: PlaybackItem, group: Int, episode: Int, onSelect: (Int, Int) -> Unit,
    onDetails: () -> Unit, onAllEpisodes: () -> Unit, modifier: Modifier = Modifier) {
    val episodes = item.groups.getOrNull(group)?.episodes.orEmpty()
    val row = rememberLazyListState()
    var showPoster by remember(item.sourceId, item.vodId) { mutableStateOf(false) }
    if (showPoster) PosterViewerDialog(item.vod) { showPoster = false }
    LaunchedEffect(group, episode, episodes.size) {
        if (episodes.isNotEmpty()) row.scrollToItem(episode.coerceIn(0, episodes.lastIndex))
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PlayerPoster(item.vod, Modifier.width(82.dp).aspectRatio(.70f).clickable { showPoster = true })
                Column(Modifier.weight(1f).clickable(onClick = onDetails), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.vod.vodName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val sourceName = item.subscriptionSite?.name?.takeIf { it.isNotBlank() }
                        ?: item.pythonPath.substringAfterLast('/').removeSuffix(".py").takeIf { it.isNotBlank() }
                        ?: item.sourceKind
                    Text("当前源：$sourceName", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val metadata = listOf(item.vod.typeName, item.vod.vodYear, item.vod.vodArea).filter { it.isNotBlank() }.joinToString(" · ")
                    if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (item.vod.vodRemarks.isNotBlank()) Text(item.vod.vodRemarks, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Column(Modifier.fillMaxWidth().clickable(onClick = onDetails).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(remember(item.vod.vodContent) { descriptionText(item.vod.vodContent) }.ifBlank { "暂无简介" },
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text("查看详情 ›", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
            }
        }
        item {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Text("播放源", Modifier.padding(start = 16.dp, top = 14.dp), style = MaterialTheme.typography.titleSmall)
            PlayerSourceRow(item.groups, group, { target ->
                val last = item.groups.getOrNull(target)?.episodes?.lastIndex ?: -1
                if (last >= 0) onSelect(target, episode.coerceIn(0, last))
            })
        }
        item {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = .5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("选集", style = MaterialTheme.typography.titleSmall)
                    Text("共 ${episodes.size} 集" + episodes.getOrNull(episode)?.let { " · 正在播放 ${it.name}" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onAllEpisodes) { Text("查看全部 ›") }
            }
            LazyRow(state = row, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(episodes, key = { index, _ -> index }) { index, value ->
                    val label = value.name.ifBlank { "第 ${index + 1} 集" }
                    val compact = episodeDisplayLabel(label, "集").let { it.isNotEmpty() && it.all(Char::isDigit) }
                    EpisodeCell(label, index == episode,
                        onClick = { onSelect(group, index) }, modifier = if (compact) Modifier.width(56.dp) else Modifier.width(156.dp))
                }
            }
            if (episodes.isEmpty()) Text("该线路暂无选集", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A media-owned poster only; never the app wallpaper and never cropped into the video frame. */
@Composable
internal fun PlayerMediaPlaceholder(vod: Vod, dimmed: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val posterHeight = minOf(maxHeight * .84f, 240.dp)
        Box(Modifier.height(posterHeight).aspectRatio(.70f), contentAlignment = Alignment.Center) {
            Text(vod.vodName.take(2).ifBlank { "映舟" }, color = Color.White.copy(alpha = .45f),
                style = MaterialTheme.typography.titleLarge)
            if (vod.vodPic.isNotBlank()) AsyncImage(vod.vodPic, "${vod.vodName}播放封面",
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dimmed) .72f else .38f)))
    }
}

@Composable
internal fun PlayerPoster(vod: Vod, modifier: Modifier = Modifier) {
    Surface(modifier.clip(RoundedCornerShape(4.dp)), color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(contentAlignment = Alignment.Center) {
            Text(vod.vodName.take(2), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (vod.vodPic.isNotBlank()) AsyncImage(vod.vodPic, contentDescription = "${vod.vodName}封面",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun PlayerDescription(vod: Vod, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("详情", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = onClose) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭详情") }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Text(vod.vodName, style = MaterialTheme.typography.titleLarge) }
            val meta = listOf(vod.typeName, vod.vodYear, vod.vodArea).filter { it.isNotBlank() }.joinToString(" · ")
            if (meta.isNotBlank()) item { Text(meta, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (vod.vodRemarks.isNotBlank()) item { Text("备注：${vod.vodRemarks}", style = MaterialTheme.typography.bodyMedium) }
            item { Text("简介", style = MaterialTheme.typography.titleSmall) }
            item { Text(remember(vod.vodContent) { descriptionText(vod.vodContent) }.ifBlank { "此播放源暂无简介" },
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}
