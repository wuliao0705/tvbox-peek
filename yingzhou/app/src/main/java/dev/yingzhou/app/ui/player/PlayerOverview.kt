package dev.yingzhou.app.ui.player

import android.text.Html
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.ui.detail.BlindSection
import dev.yingzhou.app.ui.detail.BlindVeil
import dev.yingzhou.app.ui.detail.DetailOverviewSection
import dev.yingzhou.app.ui.detail.SiteEpisodeCardSection
import dev.yingzhou.app.ui.detail.TitleDetailSections
import dev.yingzhou.app.ui.detail.detailRatingBadges
import dev.yingzhou.app.ui.detail.detailRatingText
import dev.yingzhou.app.ui.detail.ratingAccent

internal fun descriptionText(raw: String): String = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()

/**
 * 播放下半区单流（与详情同一骨架）：横幅大图+标题元信息/评分 →
 * 本集卡 → 线路 → 选集集卡横滑 → 详情区块 → 推荐货架。
 * detail 先为站点数据、外部补齐到达后替换；未匹配/短剧同骨架、
 * 外部数据缺位留空，补齐失败不影响选集与播放。
 */
@Composable
internal fun PlayerOverview(item: PlaybackItem, detail: EnrichedTitleDetail, group: Int, episode: Int,
    onSelect: (Int, Int) -> Unit, onAllEpisodes: () -> Unit,
    onSearchTitle: (String) -> Unit = {},
    onPerson: ((dev.yingzhou.app.recommendation.CastMember) -> Unit)? = null,
    recommendations: PlayerRecommendations = PlayerRecommendations(),
    recommendationOpening: Boolean = false,
    onRetryRecommendations: () -> Unit = {},
    onLoadMoreRecommendations: () -> Unit = {},
    onOpenRecommendation: (Vod) -> Unit = {},
    modifier: Modifier = Modifier) {
    val episodes = item.groups.getOrNull(group)?.episodes.orEmpty()
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.of(
        item.subscriptionSite?.name?.takeIf { it.isNotBlank() } ?: item.pythonPath,
        item.sourceKind.ifBlank { "自定义源" })
    // 外部数据门只管评分/详情区块显隐，骨架恒定（沉浸唯一骨架，
    // 不再读 detailStyle 分夜航/沉浸两套下半区）。
    val showExternal = detail.tmdbId > 0 &&
        !dev.yingzhou.app.recommendation.TitleDetailRules.shouldSkipTmdbMatch(
            item.vod.typeName, item.vod.vodClass,
            item.vod.contentType, item.vod.vodRemarks)
    val badges = if (showExternal) detailRatingBadges(detail.ratings) else emptyList()
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
        item(key = "now") {
            Column(Modifier.fillMaxWidth()) {
                // 背景横幅+大标题压下沿，与详情页沉浸头图同骨架；
                // 视频在上方，下方不重复大播放键。无图时只留标题行。
                val banner = detail.backdrop.ifBlank {
                    detail.poster.ifBlank { item.vod.vodPic } }
                if (banner.isNotBlank()) {
                    Box(Modifier.fillMaxWidth().height(118.dp)) {
                        AsyncImage(banner, null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = .18f), Color.Transparent,
                                MaterialTheme.colorScheme.background.copy(alpha = .88f),
                                MaterialTheme.colorScheme.background))))
                        Text(item.vod.vodName,
                            Modifier.align(Alignment.BottomStart)
                                .padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (banner.isBlank()) Text(item.vod.vodName, style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(listOf(sourceName, episodes.getOrNull(episode)?.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (badges.isNotEmpty()) BlindVeil(BlindSection.RATING,
                        identity = item.sourceId + "|" + item.vodId + "|" +
                            badges.joinToString(",") { it.source }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            badges.forEach { badge ->
                                val accent = ratingAccent(badge.source)
                                Row(
                                    Modifier.clip(RoundedCornerShape(50))
                                        .background(accent.copy(alpha = .16f))
                                        .border(1.dp, accent.copy(alpha = .55f), RoundedCornerShape(50))
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
                                    Text("${badge.source} ${detailRatingText(badge.score)}",
                                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                        color = accent, maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "episode-card") {
            // 本集卡：剧照 + E编号/集名/介绍/时长，资料缺失逐层兜底收起。
            val info = EpisodeInfoRules.card(
                episodeName = episodes.getOrNull(episode)?.name.orEmpty(),
                episodeIndex = episode,
                vodOverview = detail.overview.ifBlank { item.vod.vodContent },
                vodDuration = detail.duration.ifBlank { item.vod.vodDuration },
                stillFallback = detail.stills.firstOrNull()?.thumb.orEmpty()
                    .ifBlank { detail.backdrop.ifBlank { item.vod.vodBackdrop } })
            var overviewExpanded by remember(item.vodId, episode) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp)
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 8.dp, bottomEnd = 22.dp, bottomStart = 8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .55f))
                // 整卡点按展开/收起本集简介；详情区块就在下方单流，
                // 不再另开 ⓘ 弹层重复一份。
                .clickable(role = Role.Button,
                    onClickLabel = if (overviewExpanded) "收起简介" else "展开简介") {
                    overviewExpanded = !overviewExpanded
                }
                .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (info.stillUrl.isNotBlank()) AsyncImage(info.stillUrl, "本集剧照",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(width = 112.dp, height = 64.dp)
                        .clip(RoundedCornerShape(topStart = 14.dp, topEnd = 5.dp, bottomEnd = 14.dp, bottomStart = 5.dp)))
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text(listOf(info.label, info.title).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOf(info.runtimeLabel, info.airDateLabel).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
                    if (info.overview.isNotBlank()) Text(descriptionText(info.overview),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (overviewExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
        if (item.groups.size > 1) item(key = "sources") {
            Text("线路", Modifier.padding(
                    start = dev.yingzhou.app.ui.YzSpace.page, top = 14.dp, bottom = 2.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            PlayerSourceRow(item.groups, group, { target ->
                val urls = item.groups.getOrNull(target)?.episodes?.map { it.url }.orEmpty()
                dev.yingzhou.app.player.PlaybackChainRules.nearestPlayable(urls, episode)
                    ?.let { onSelect(target, it) }
            })
        }
        item(key = "episodes") {
            // 选集集卡横滑与详情页同骨架：当前集高亮+「播放中」标记
            // 并自动滚进视口，数字格只进全部选集面板。
            SiteEpisodeCardSection(
                episodes = episodes,
                stillUrl = detail.stills.firstOrNull()?.thumb.orEmpty()
                    .ifBlank { detail.backdrop.ifBlank {
                        detail.poster.ifBlank { item.vod.vodPic } } },
                highlightEpisode = episode,
                highlightTag = "播放中",
                onPick = { index -> onSelect(group, index) },
                onOpenAllEpisodes = onAllEpisodes,
            )
        }
        // 详情区块（简介/演职/剧照/预告/短评/相关）滚动即可见；
        // 相关推荐点按走找片源覆盖层（onSearchTitle），不另起页面。
        item(key = "detail-sections") {
            if (showExternal) {
                TitleDetailSections(detail, onSearchTitle = onSearchTitle, onPerson = onPerson)
            } else if (detail.overview.isNotBlank()) {
                DetailOverviewSection(detail.overview)
            }
        }
        // 推荐并入单流尾部货架，不再是独立页签。
        item(key = "recommendations") {
            PlayerRecommendationShelf(
                state = recommendations, opening = recommendationOpening,
                onRetry = onRetryRecommendations, onOpen = onOpenRecommendation,
                onLoadMore = onLoadMoreRecommendations)
        }
    }
}

/** A media-owned poster only; never the app wallpaper and never cropped into the video frame. */
@Composable
internal fun PlayerMediaPlaceholder(vod: Vod, dimmed: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        val posterHeight = minOf(maxHeight * .84f, 240.dp)
        Box(Modifier.height(posterHeight).aspectRatio(.70f), contentAlignment = Alignment.Center) {
            if (vod.vodPic.isBlank()) Text(vod.vodName.ifBlank { "映舟" },
                color = Color.White.copy(alpha = .45f),
                style = MaterialTheme.typography.titleLarge,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp))
            if (vod.vodPic.isNotBlank()) AsyncImage(vod.vodPic, "${vod.vodName}播放封面",
                contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dimmed) .72f else .38f)))
    }
}

@Composable
internal fun PlayerPoster(vod: Vod, modifier: Modifier = Modifier) {
    Surface(modifier.clip(RoundedCornerShape(topStart = 6.dp, topEnd = 30.dp, bottomEnd = 6.dp, bottomStart = 30.dp)), color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(contentAlignment = Alignment.Center) {
            if (vod.vodPic.isBlank()) Text(vod.vodName.ifBlank { "映舟" },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp))
            if (vod.vodPic.isNotBlank()) AsyncImage(vod.vodPic, contentDescription = "${vod.vodName}封面",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
