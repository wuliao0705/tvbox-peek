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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.CastMember
import dev.yingzhou.app.recommendation.CommentInfo
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.recommendation.RatingInfo
import dev.yingzhou.app.recommendation.StillImage
import dev.yingzhou.app.recommendation.TitleDetailRepository
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TrailerInfo
import dev.yingzhou.app.ui.appGlyph
import java.util.Locale

/**
 * 豆瓣样式详情信息区：大图头图 + 海报标题 + 评分 + 简介 + 演员/剧照/预告/短评。
 * 先用站点数据即时渲染，外部补齐（豆瓣/TMDB）到达后原地替换；失败静默保持站点数据。
 * 颜色全部走 MaterialTheme，图标走 appGlyph；无数据的分区直接隐藏，不占位造假。
 */
@Composable
internal fun rememberTitleDetail(vod: Vod, key: String): EnrichedTitleDetail {
    val context = LocalContext.current.applicationContext
    val repository = remember(context) { TitleDetailRepository(context) }
    var detail by remember(key) { mutableStateOf(TitleDetailRules.merge(vod, null, null)) }
    LaunchedEffect(key) {
        // enrich 内部已吞掉全部网络/解析失败并降级为站点数据，不会打断播放。
        detail = repository.enrich(vod)
    }
    return detail
}

/** 头图 + 海报 + 标题/元信息/评分。overlay 供独立详情页放返回/收藏按钮。 */
@Composable
internal fun TitleDetailHeader(
    vod: Vod,
    detail: EnrichedTitleDetail,
    sourceName: String = "",
    overlay: @Composable () -> Unit = {},
) {
    val surface = MaterialTheme.colorScheme.surface
    // 样式二（横版大图，默认）：头图加高、标题压图底渐变上；样式一保持海报重叠排版。
    // 此前样式只作用于推荐货架，详情页选了样式二也毫无变化——现在真正生效。
    val headerContext = LocalContext.current.applicationContext
    val wideStyle = remember(headerContext) {
        dev.yingzhou.app.recommendation.DiscoverPreferences(headerContext).read().style ==
            dev.yingzhou.app.recommendation.TmdbStyle.STYLE2
    }
    var showPoster by remember(vod.vodId) { mutableStateOf(false) }
    if (showPoster) dev.yingzhou.app.ui.player.PosterViewerDialog(
        vod.copy(vodPic = detail.poster.ifBlank { vod.vodPic })) { showPoster = false }
    Box(Modifier.fillMaxWidth()) {
        Column {
            Box(Modifier.fillMaxWidth().height(if (wideStyle) 264.dp else 208.dp)) {
                when {
                    detail.backdrop.isNotBlank() -> DetailFallbackImage(
                        TitleDetailRules.imageCandidates(detail.backdrop, detail.poster, vod.vodPic),
                        "${vod.vodName}剧照大图", Modifier.fillMaxSize(),
                    )
                    detail.poster.isNotBlank() || vod.vodPic.isNotBlank() -> DetailFallbackImage(
                        TitleDetailRules.imageCandidates(detail.poster, vod.vodPic), null,
                        // 无横版大图时海报放大模糊作氛围底（API<31 自动无模糊，仍有蒙层兜底）。
                        Modifier.fillMaxSize().blur(28.dp),
                    )
                    else -> Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant,
                                    MaterialTheme.colorScheme.surface,
                                )
                            )
                        )
                    )
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .42f),
                            .28f to Color.Black.copy(alpha = .12f),
                            .5f to Color.Transparent,
                            1f to surface,
                        )
                    )
                )
                overlay()
            }
            Spacer(Modifier.height(58.dp))
        }
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(
                Modifier.width(104.dp).aspectRatio(2f / 3f)
                    .shadow(4.dp, RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
                    .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { showPoster = true },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    vod.vodName.take(2), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DetailFallbackImage(
                    TitleDetailRules.imageCandidates(detail.poster, vod.vodPic, detail.backdrop),
                    "${vod.vodName}海报", Modifier.fillMaxSize(),
                )
            }
            Column(
                Modifier.weight(1f).padding(bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    vod.vodName, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val meta = listOf(
                    detail.year, detail.area,
                    detail.genres.joinToString(" / "), detail.duration, vod.vodLang,
                ).filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotBlank()) Text(
                    meta, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (detail.directors.isNotEmpty()) Text(
                    "导演：${detail.directors.joinToString(" / ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (vod.vodRemarks.isNotBlank()) Text(
                    vod.vodRemarks, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (sourceName.isNotBlank()) Text(
                    "当前源：$sourceName", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (detail.ratings.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            detail.ratings.forEach { rating -> RatingBlock(rating) }
            if (detail.matchedSources.isNotEmpty()) Text(
                "资料来源：${detail.matchedSources.joinToString(" / ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RatingBlock(rating: RatingInfo) {
    // 评分徽章：胶囊底色承载分数/星级/来源，豆瓣与 TMDB 一眼分开。
    Column(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .5f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                String.format(Locale.ROOT, "%.1f", rating.score),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
            )
            Column(Modifier.padding(bottom = 4.dp)) {
                StarRow(rating.score / 2.0)
                Text(
                    rating.source + if (rating.count > 0) " · ${formatCount(rating.count)}人评" else "评分",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 5 星制星级（分数/2），半星以四舍五入到整星呈现，避免自绘图标。 */
@Composable
internal fun StarRow(stars: Double, modifier: Modifier = Modifier) {
    val filled = kotlin.math.round(stars).toInt().coerceIn(0, 5)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        repeat(5) { index ->
            Icon(
                appGlyph(if (index < filled) "favorite-filled" else "favorite"),
                contentDescription = null, modifier = Modifier.size(14.dp),
                tint = if (index < filled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .35f),
            )
        }
    }
}

private fun formatCount(count: Int): String = when {
    count >= 10_000 -> String.format(Locale.ROOT, "%.1f万", count / 10_000.0)
    else -> count.toString()
}

@Composable
internal fun DetailSectionTitle(
    title: String, glyph: String? = null, compact: Boolean = false,
) {
    // 豆瓣式分区标题：纯文字层级，不带彩色图标。compact 供选集区收紧占高。
    Text(
        title,
        Modifier.fillMaxWidth().padding(
            start = 16.dp, end = 16.dp,
            top = if (compact) 14.dp else 24.dp, bottom = if (compact) 6.dp else 12.dp),
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
    )
}

/**
 * 图片候选回退：按 imageCandidates 顺序逐个尝试，失败自动切下一候选，
 * 全失败不渲染（调用方占位底/首字兜底）。解决豆瓣图 418/403、TMDB 大图
 * 死链、站点海报失效时整块灰图——任一源活着就显示。
 */
@Composable
internal fun DetailFallbackImage(
    urls: List<String>, contentDescription: String?, modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val candidates = remember(urls) { TitleDetailRules.imageCandidates(*urls.toTypedArray()) }
    var index by remember(candidates) { mutableIntStateOf(0) }
    val current = candidates.getOrNull(index) ?: return
    AsyncImage(
        model = current, contentDescription = contentDescription,
        modifier = modifier, contentScale = contentScale,
        onError = { if (index < candidates.lastIndex) index++ },
    )
}

/**
 * 空分区占位（TMDB 页专用）：分区标题 + 一句引导，结构常驻不消失。
 * 普通详情/播放页默认不显示空分区，避免页面被空壳占满。
 */
@Composable
internal fun DetailEmptySection(title: String, hint: String, glyph: String? = null) {
    DetailSectionTitle(title, glyph)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .38f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(appGlyph(glyph ?: "info"), contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(hint, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 站点简介常带 HTML 标签/实体，展示前清洗为纯文本（外部简介本就是纯文本）。 */
internal fun plainOverview(raw: String): String = raw
    // 站点简介偶有整页 HTML，清洗正则在主线程 remember 里跑，先封顶防卡帧。
    .take(20_000)
    .replace(Regex("(?i)<br\\s*/?>"), "\n")
    .replace(Regex("(?i)</p\\s*>"), "\n")
    .replace(Regex("<[^>]+>"), "")
    .replace("&nbsp;", " ").replace("&amp;", "&")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
    .lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")

@Composable
internal fun DetailOverviewSection(
    rawOverview: String, showEmpty: Boolean = false, emptyHint: String = "",
) {
    val overview = remember(rawOverview) { plainOverview(rawOverview) }
    if (overview.isBlank()) {
        if (showEmpty) DetailEmptySection("简介", emptyHint.ifBlank { "暂无简介。" }, "book")
        return
    }
    var expanded by remember(overview) { mutableStateOf(false) }
    DetailSectionTitle("简介", "book")
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text(
            overview.trim(), style = MaterialTheme.typography.bodyMedium.copy(lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.25f),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .82f),
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
        )
        if (overview.length > 110) TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "收起" else "展开全部")
            Icon(
                appGlyph("expand"), contentDescription = null, Modifier.size(16.dp),
            )
        }
    }
}

@Composable
internal fun DetailCastSection(
    cast: List<CastMember>, title: String = "演员表",
    showEmpty: Boolean = false, emptyHint: String = "",
    onPerson: ((CastMember) -> Unit)? = null,
) {
    if (cast.isEmpty()) {
        if (showEmpty) DetailEmptySection(title, emptyHint.ifBlank { "暂无$title。" }, "user")
        return
    }
    DetailSectionTitle(title, "user")
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(cast, key = { index, it -> "$index|${it.personId}|${it.name}|${it.role}" }) { _, person ->
            Column(
                Modifier.width(68.dp)
                    // 全部演员可点：TMDB 人物进介绍+相关作品，豆瓣/站点演员进演员页搜其作品。
                    .then(if (onPerson != null)
                        Modifier.clickable { onPerson(person) } else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        person.name.take(1), style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DetailFallbackImage(listOf(person.photo), person.name, Modifier.fillMaxSize())
                }
                Text(
                    person.name, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (person.role.isNotBlank()) Text(
                    person.role, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun DetailStillsSection(
    stills: List<StillImage>, showEmpty: Boolean = false, emptyHint: String = "",
) {
    if (stills.isEmpty()) {
        if (showEmpty) DetailEmptySection("剧照", emptyHint.ifBlank { "暂无剧照。" }, "image")
        return
    }
    var viewing by remember(stills) { mutableIntStateOf(-1) }
    DetailSectionTitle("剧照", "image")
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(stills, key = { index, still -> index.toString() + "|" + still.thumb }) { index, still ->
            Box(
                Modifier.width(160.dp).aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { viewing = index },
                contentAlignment = Alignment.Center,
            ) {
                Icon(appGlyph("image"), contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f))
                DetailFallbackImage(
                    TitleDetailRules.imageCandidates(still.thumb, still.full),
                    still.caption.ifBlank { "剧照" }, Modifier.fillMaxSize(),
                )
            }
        }
    }
    if (viewing in stills.indices) StillViewerDialog(stills, viewing, { viewing = it }) { viewing = -1 }
}

@Composable
private fun StillViewerDialog(
    stills: List<StillImage>, index: Int, onIndex: (Int) -> Unit, onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            val still = stills[index]
            DetailFallbackImage(
                TitleDetailRules.imageCandidates(still.full, still.thumb),
                still.caption.ifBlank { "剧照大图" },
                Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            )
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Color.Black.copy(alpha = .45f)).padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(appGlyph("close"), "关闭剧照", tint = Color.White)
                }
                Text(
                    still.caption.ifBlank { "剧照" }, Modifier.weight(1f), color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text("${index + 1} / ${stills.size}", color = Color.White.copy(alpha = .8f),
                    style = MaterialTheme.typography.labelMedium)
            }
            if (index > 0) IconButton(
                onClick = { onIndex(index - 1) },
                modifier = Modifier.align(Alignment.CenterStart).padding(8.dp),
            ) { Icon(appGlyph("left"), "上一张", tint = Color.White) }
            if (index < stills.lastIndex) IconButton(
                onClick = { onIndex(index + 1) },
                modifier = Modifier.align(Alignment.CenterEnd).padding(8.dp),
            ) { Icon(appGlyph("next"), "下一张", tint = Color.White) }
        }
    }
}

@Composable
internal fun DetailTrailersSection(
    trailers: List<TrailerInfo>, showEmpty: Boolean = false, emptyHint: String = "",
) {
    if (trailers.isEmpty()) {
        if (showEmpty) DetailEmptySection("预告片", emptyHint.ifBlank { "暂无预告片。" }, "play-circle")
        return
    }
    // 预告片一律 App 内播（用户口径）：豆瓣 mp4 走内置 ExoPlayer，
    // YouTube 走内嵌页，不再 ACTION_VIEW 跳外部应用。
    var playing by remember(trailers) { mutableStateOf<TrailerInfo?>(null) }
    DetailSectionTitle("预告片", "play-circle")
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(trailers, key = { index, it -> "$index:${it.url}" }) { _, trailer ->
            Column(
                Modifier.width(184.dp).clickable { playing = trailer },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    DetailFallbackImage(listOf(trailer.cover), trailer.title, Modifier.fillMaxSize())
                    Box(
                        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .18f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            appGlyph("play-circle"), "播放预告片", Modifier.size(34.dp),
                            tint = Color.White,
                        )
                    }
                    if (trailer.runtime.isNotBlank()) Text(
                        trailer.runtime,
                        Modifier.align(Alignment.BottomEnd).padding(8.dp)
                            .background(Color.Black.copy(alpha = .55f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        color = Color.White, style = MaterialTheme.typography.labelSmall,
                    )
                }
                Text(
                    trailer.title, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (trailer.source.isNotBlank()) Text(
                    "来源：${trailer.source}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    playing?.let { trailer -> TrailerPlayerDialog(trailer) { playing = null } }
}

/** YouTube 观看页提取视频 id（TMDB 预告）；非 YouTube 返回 null。 */
internal fun youtubeVideoId(url: String): String? {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
    val host = uri.host.orEmpty().lowercase()
    val segments = uri.path.orEmpty().split('/').filter { it.isNotBlank() }
    return when {
        host == "youtu.be" -> segments.firstOrNull()
        host == "youtube.com" || host.endsWith(".youtube.com") ->
            uri.query.orEmpty().split('&').firstNotNullOfOrNull { pair ->
                pair.split('=', limit = 2).takeIf { it.size == 2 && it[0] == "v" }?.get(1)
            } ?: segments.getOrNull(1)?.takeIf { segments.firstOrNull() == "embed" }
        else -> null
    }?.takeIf { it.isNotBlank() }
}

/**
 * 预告片 App 内播放弹窗：豆瓣 mp4/m3u8 直链用内置 ExoPlayer（带豆瓣防盗链头，
 * 无 Referer 时 vt*.doubanio.com 回 418），YouTube 用内嵌播放页。关闭即释放播放器。
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TrailerPlayerDialog(trailer: TrailerInfo, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(Color.Black),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(appGlyph("close"), "关闭预告片", tint = Color.White)
                }
                Text(
                    trailer.title, Modifier.weight(1f), color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            val youtubeId = remember(trailer.url) { youtubeVideoId(trailer.url) }
            if (youtubeId != null) {
                var webError by remember(trailer.url) { mutableStateOf<String?>(null) }
                var webRetry by remember(trailer.url) { mutableIntStateOf(0) }
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
                    androidx.compose.runtime.key(webRetry) {
                        androidx.compose.ui.viewinterop.AndroidView(
                            factory = { ctx ->
                                android.webkit.WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    webViewClient = object : android.webkit.WebViewClient() {
                                        override fun onReceivedError(
                                            view: android.webkit.WebView?,
                                            request: android.webkit.WebResourceRequest?,
                                            error: android.webkit.WebResourceError?,
                                        ) {
                                            if (request?.isForMainFrame == true)
                                                webError = "预告片加载失败，请检查网络后重试"
                                        }
                                        override fun onRenderProcessGone(
                                            view: android.webkit.WebView?,
                                            detail: android.webkit.RenderProcessGoneDetail?,
                                        ): Boolean {
                                            // 不处理系统会杀整个进程；显示重试，重试会重建 WebView。
                                            webError = "预告片渲染进程已退出，请重试"
                                            view?.let { runCatching { it.destroy() } }
                                            return true
                                        }
                                    }
                                    loadUrl("https://www.youtube.com/embed/$youtubeId?autoplay=1&playsinline=1")
                                }
                            },
                            onRelease = { it.stopLoading(); it.destroy() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    webError?.let { message ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { webError = null; webRetry++ }) {
                                Text("重试", color = Color.White)
                            }
                        }
                    }
                }
            } else {
                TrailerExoPlayer(trailer)
            }
            if (trailer.source.isNotBlank()) Text(
                "来源：${trailer.source}",
                Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                color = Color.White.copy(alpha = .7f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun TrailerExoPlayer(trailer: TrailerInfo) {
    val context = LocalContext.current
    var error by remember(trailer.url) { mutableStateOf<String?>(null) }
    var buffering by remember(trailer.url) { mutableStateOf(true) }
    var retry by remember(trailer.url) { mutableIntStateOf(0) }
    val player = remember(trailer.url, retry) {
        val headers = dev.yingzhou.app.recommendation.DoubanMedia.headersFor(trailer.url)
        val dataSource = androidx.media3.datasource.DefaultDataSource.Factory(
            context,
            androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
                dev.yingzhou.app.net.SharedHttp.builder()
                    .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS).build())
                .setUserAgent(headers["User-Agent"] ?: "Yingzhou/0.15 (Android)")
                .setDefaultRequestProperties(headers),
        )
        androidx.media3.exoplayer.ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSource)
            )
            .build().apply {
                setMediaItem(androidx.media3.common.MediaItem.fromUri(trailer.url))
                addListener(object : androidx.media3.common.Player.Listener {
                    override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                        error = "预告片播放失败：${e.errorCodeName}"
                        buffering = false
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        buffering = state == androidx.media3.common.Player.STATE_BUFFERING
                    }
                })
                prepare()
                playWhenReady = true
            }
    }
    androidx.compose.runtime.DisposableEffect(player) {
        onDispose { player.release() }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                androidx.media3.ui.PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                }
            },
            // 重试会新建 ExoPlayer：必须重绑，否则 PlayerView 还挂着已释放的旧播放器。
            update = { view -> if (view.player !== player) view.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        if (buffering && error == null)
            androidx.compose.material3.CircularProgressIndicator(color = Color.White)
        error?.let { message ->
            Column(
                Modifier.padding(16.dp).background(Color.Black.copy(alpha = .65f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(message, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { error = null; buffering = true; retry++ }) {
                    Text("重试", color = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun DetailCommentsSection(detail: EnrichedTitleDetail, showEmpty: Boolean = false) {
    val comments = detail.comments
    if (comments.isEmpty() && detail.reviews.isEmpty()) {
        // 评论页签专用空态：点开不能白屏，说明来源与下一步。
        if (showEmpty) DetailEmptySection(
            "评论", "暂无短评/长评。匹配到豆瓣条目后，这里会显示热门短评与长评。", "danmaku")
        return
    }
    val context = LocalContext.current
    if (comments.isNotEmpty()) {
        val totalLabel = if (detail.commentTotal > comments.size)
            "短评 · 共 ${formatCount(detail.commentTotal)} 条" else "短评 · ${comments.size} 条"
        DetailSectionTitle(totalLabel, "danmaku")
        // 分段展开：先 8 条，每次 +10，避免 40 条一次铺满详情页。
        var shown by remember(comments) { mutableIntStateOf(8) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            comments.take(shown).forEachIndexed { index, comment ->
                CommentRow(comment)
                if (index < minOf(shown, comments.size) - 1) HorizontalDivider(
                    Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "短评来自豆瓣公开数据 · 热门排序",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shown < comments.size) TextButton(onClick = { shown += 10 }) {
                    Text("展开更多（还剩 ${comments.size - shown} 条）")
                } else if (comments.size > 8) TextButton(onClick = { shown = 8 }) {
                    Text("收起短评")
                }
            }
        }
    }
    if (detail.reviews.isNotEmpty()) {
        DetailSectionTitle("长评 · ${detail.reviews.size} 篇", "book")
        var shownReviews by remember(detail.reviews) { mutableIntStateOf(3) }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            detail.reviews.take(shownReviews).forEach { review ->
                var expanded by remember(review.title, review.author) { mutableStateOf(false) }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f),
                    modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                ) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(review.title, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = if (expanded) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(review.author, style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            if (review.stars > 0) StarRow(review.stars.toDouble())
                            if (review.time.isNotBlank()) Text(review.time,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (review.votes > 0) Text("${formatCount(review.votes)} 有用",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (review.summary.isNotBlank()) Text(
                            review.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                            maxLines = if (expanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(if (expanded) "收起" else "展开长评",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (shownReviews < detail.reviews.size) TextButton(
                    onClick = { shownReviews += 4 }) {
                    Text("更多长评（还剩 ${detail.reviews.size - shownReviews} 篇）")
                } else Spacer(Modifier.width(1.dp))
                // 长评原文入口：豆瓣条目页（短评/长评全量在那边）。
                if (detail.doubanId.isNotBlank()) TextButton(onClick = {
                    val url = "https://movie.douban.com/subject/${detail.doubanId}/reviews"
                    runCatching {
                        context.startActivity(android.content.Intent(
                            android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                    }
                }) { Text("去豆瓣看全部长评") }
            }
        }
    }
}

@Composable
private fun CommentRow(comment: CommentInfo) {
    var expanded by remember(comment.author, comment.text) { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(comment.author.take(1), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            DetailFallbackImage(listOf(comment.avatar), comment.author, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    comment.author, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (comment.stars > 0) StarRow(comment.stars.toDouble())
                if (comment.time.isNotBlank()) Text(
                    comment.time, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                comment.text, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { expanded = !expanded },
            )
            if (comment.votes > 0) Text(
                "${formatCount(comment.votes)} 人觉得有用",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** TMDB 相关推荐（只展示资料，不冒充站点可播条目）；站点推荐仍走播放页「推荐」页签。 */
@Composable
internal fun DetailRelatedSection(
    detail: EnrichedTitleDetail, onSearchTitle: (String) -> Unit = {},
    showEmpty: Boolean = false, emptyHint: String = "",
) {
    if (detail.related.isEmpty()) {
        if (showEmpty) DetailEmptySection("相关推荐", emptyHint.ifBlank { "暂无相关推荐。" }, "film")
        return
    }
    DetailSectionTitle("相关推荐", "film")
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        itemsIndexed(detail.related, key = { index, it -> "$index:${it.key}" }) { _, title ->
            Column(Modifier.width(100.dp).clickable { onSearchTitle(title.title) },
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.poster))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title.title.take(2), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DetailFallbackImage(listOf(title.poster), title.title, Modifier.fillMaxSize())
                }
                Text(
                    title.title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (title.year.isNotBlank()) Text(
                        title.year, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (title.rating.isNotBlank())
                        dev.yingzhou.app.ui.YzRating(title.rating)
                }
            }
        }
    }
}

/**
 * 简介之后的全部资料分区（演员/剧照/预告/短评/相关推荐），播放页与独立详情页共用。
 * includeComments=false 时评论只在播放页「评论」页签出现，简介页不重复铺。
 */
@Composable
internal fun TitleDetailSections(
    detail: EnrichedTitleDetail, onSearchTitle: (String) -> Unit = {},
    onPerson: ((CastMember) -> Unit)? = null, includeComments: Boolean = true,
) {
    DetailOverviewSection(detail.overview)
    DetailCastSection(detail.cast, onPerson = onPerson)
    DetailStillsSection(detail.stills)
    DetailTrailersSection(detail.trailers)
    if (includeComments) DetailCommentsSection(detail)
    DetailRelatedSection(detail, onSearchTitle)
    Spacer(Modifier.height(24.dp))
}
