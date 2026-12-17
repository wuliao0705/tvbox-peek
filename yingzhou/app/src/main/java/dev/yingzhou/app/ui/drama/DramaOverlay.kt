package dev.yingzhou.app.ui.drama

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.*

@Composable
internal fun BoxScope.DramaOverlay(
    continuous: Boolean, card: Vod?, item: PlaybackItem?, session: DramaSession,
    state: PlaybackService.PlaybackState, service: PlaybackService, clean: Boolean,
    comments: Boolean, speed: Float, back: () -> Unit, sites: () -> Unit,
    search: () -> Unit, onClean: (Boolean) -> Unit, onComments: () -> Unit,
    onSpeed: (Float) -> Unit, picker: () -> Unit, series: () -> Unit,
    onDanmakuSettings: () -> Unit, refresh: () -> Unit = {},
    siteName: String = "", controlsVisible: Boolean = true,
    related: List<Vod> = emptyList(), onOpenRelated: (Vod) -> Unit = {},
) {
    val line = session.series?.groups?.getOrNull(session.line)
    val detail = session.series?.vod?.takeIf { it.vodId == card?.vodId } ?: card
    val failure = session.error.ifEmpty { if (item != null && state.error != null) "本集播放失败" else "" }
    if (failure.isNotEmpty()) {
        Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp)
            .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
            .background(Color.Black.copy(.62f))
            .border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.card))
            .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(failure, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            TextButton({ session.retry(service) }) { Text("重新加载") }
        }
    } else if (session.loading || state.resolvingNext) {
        CircularProgressIndicator(Modifier.size(34.dp).align(Alignment.Center), strokeWidth = 2.dp, color = Color.White)
    } else if (item != null && !state.playing) {
        Box(Modifier.align(Alignment.Center).size(80.dp)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(Color.Black.copy(alpha = .38f))
            .border(1.dp, Color.White.copy(alpha = .18f),
                androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(dev.yingzhou.app.ui.appGlyph("play"), "已暂停", Modifier.size(40.dp),
                tint = Color.White.copy(.92f))
        }
    }

    if (clean) {
        IconButton({ onClean(false) }, Modifier.align(Alignment.TopEnd).statusBarsPadding()) {
            Icon(dev.yingzhou.app.ui.appGlyph("fullscreen-exit"), "恢复控件", tint = Color.White.copy(.9f))
        }
        return
    }

    val shade = Color.Black.copy(.79f)
    if (controlsVisible) {
        if (continuous) {
            DramaRecommendationTopBar(siteName = siteName.ifBlank { session.site.record.name },
                onRefresh = refresh, onSites = sites, onSearch = search, onClean = onClean,
                singleTitle = "连续看", onBack = back)
        } else {
            DramaRecommendationTopBar(siteName = siteName.ifBlank { session.site.record.name },
                onRefresh = refresh, onSites = sites, onSearch = search, onClean = onClean)
        }
    }
    BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        val compact = maxHeight < 480.dp
        val railInset = if (continuous) 0.dp else dev.yingzhou.app.ui.bottomBarClearance()
        Column(Modifier.fillMaxWidth().padding(bottom = railInset)
            .background(Brush.verticalGradient(listOf(
                Color.Transparent, Color.Black.copy(.30f), shade, Color.Black.copy(.93f))))
            .then(if (continuous) Modifier.navigationBarsPadding() else Modifier)
            .padding(start = 16.dp, end = 10.dp, top = if (compact) 10.dp else 76.dp,
                bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f).padding(end = 10.dp, bottom = 6.dp)) {
                    if (!compact && !detail?.vodRemarks.isNullOrBlank()) Text(detail!!.vodRemarks,
                        Modifier.clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip))
                            .background(Spark.copy(alpha = .18f))
                            .border(1.dp, Spark.copy(alpha = .35f), RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color(0xffffc4b8), style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail?.vodName.orEmpty(), Modifier.padding(vertical = 7.dp), fontWeight = FontWeight.Bold,
                        fontSize = if (compact) 17.sp else 22.sp, lineHeight = 28.sp,
                        maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                    if (!compact && !detail?.vodContent.isNullOrBlank()) Text(detail!!.vodContent.trim(),
                        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = .92f))
                    if (state.nextError != null && item != null) TextButton(service::retryNext) { Text("下集加载失败，重试") }
                    if (related.isNotEmpty()) {
                        Text("其他季", color = Pearl, style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.padding(bottom = 6.dp)) {
                            items(related, key = { it.vodId }) { season ->
                                Surface(onClick = { onOpenRelated(season) }, color = Color.White.copy(.14f),
                                    contentColor = Color.White, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .18f))) {
                                    Text(DramaRules.seasonLabel(season),
                                        Modifier.heightIn(min = 40.dp).padding(horizontal = 13.dp, vertical = 10.dp),
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        if (line != null) Surface(onClick = picker, color = Color.White.copy(.14f),
                            contentColor = Color.White, shape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.chip),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .18f)),
                            modifier = Modifier.weight(1f, false)) {
                            Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(dev.yingzhou.app.ui.appGlyph("list"), null, Modifier.size(16.dp))
                                Text(" ${line.episodes.getOrNull(session.episode)?.name ?: "选集"} / ${line.episodes.size} 集",
                                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (!continuous && line != null) TextButton(series,
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("连续看", color = Spark, fontWeight = FontWeight.Bold)
                            Icon(dev.yingzhou.app.ui.appGlyph("chevron"), null,
                                Modifier.size(16.dp), tint = Spark)
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    DramaButton(dev.yingzhou.app.ui.appGlyph("bookmark"), if (session.favorite) "已追" else "追剧", session.favorite, session::toggleFollow)
                    DramaButton(dev.yingzhou.app.ui.appGlyph(if (comments) "danmaku" else "danmaku-off"),
                        if (comments) "弹幕开" else "弹幕关", comments, onComments)
                    DramaButton(dev.yingzhou.app.ui.appGlyph("equalizer"), "弹幕样式", false, onDanmakuSettings)
                    Box {
                        var expanded by remember { mutableStateOf(false) }
                        DramaButton(dev.yingzhou.app.ui.appGlyph("speed"), "${speed}×", speed != 1f) { expanded = true }
                        DropdownMenu(expanded, { expanded = false }) {
                            for (value in listOf(.75f, 1f, 1.25f, 1.5f, 2f)) DropdownMenuItem(
                                text = { Text("$value ×", color = if (value == speed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) },
                                onClick = { expanded = false; onSpeed(value) })
                        }
                    }
                }
            }
            if (item != null && state.durationMs > 0L) key(item.identity) {
                var scrub by remember { mutableStateOf<Float?>(null) }
                val position = scrub ?: state.positionMs.toFloat() / state.durationMs
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock((position * state.durationMs).toLong()), style = MaterialTheme.typography.labelSmall)
                    Slider(position.coerceIn(0f, 1f), { scrub = it }, Modifier.weight(1f).padding(horizontal = 10.dp),
                        onValueChangeFinished = {
                            if (item === service.activeItem()) scrub?.let { service.kernel.seekTo((it * state.durationMs).toLong()) }
                            scrub = null
                        }, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Spark,
                            inactiveTrackColor = Color.White.copy(.3f)))
                    Text(clock(state.durationMs), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun clock(ms: Long): String = "${ms.coerceAtLeast(0) / 60000}:${(ms.coerceAtLeast(0) / 1000 % 60).toString().padStart(2, '0')}"

@Composable
private fun DramaButton(icon: ImageVector, label: String, selected: Boolean, action: () -> Unit) {
    Column(Modifier.widthIn(min = 56.dp).heightIn(min = 56.dp).clickable(onClick = action)
        .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (selected) Spark.copy(alpha = .20f) else Color.Black.copy(alpha = .34f))
            .border(1.dp, if (selected) Spark.copy(alpha = .55f) else Color.White.copy(alpha = .16f),
                androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(24.dp), tint = if (selected) Spark else Color.White)
        }
        Text(label, style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Spark else Color.White)
    }
}
