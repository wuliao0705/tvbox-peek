package dev.yingzhou.app.ui.player

import android.text.Html
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.ui.detail.BlindSection
import dev.yingzhou.app.ui.detail.BlindVeil
import dev.yingzhou.app.ui.detail.DetailCastSection
import dev.yingzhou.app.ui.detail.DetailCommentsSection
import dev.yingzhou.app.ui.detail.DetailRelatedSection
import dev.yingzhou.app.ui.detail.DetailStillsSection
import dev.yingzhou.app.ui.detail.DetailTrailersSection
import dev.yingzhou.app.ui.detail.castWithDirectors
import dev.yingzhou.app.ui.detail.detailMetaLine
import dev.yingzhou.app.ui.detail.detailRatingBadges
import dev.yingzhou.app.ui.detail.detailRatingCountLabel
import dev.yingzhou.app.ui.detail.detailRatingText
import dev.yingzhou.app.ui.detail.ratingAccent
import dev.yingzhou.app.ui.upgrade20261224.MetadataFallback
import dev.yingzhou.app.ui.upgrade20261224.PlayerSkeleton
import dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
import dev.yingzhou.app.ui.upgrade20261224.TitleCoverCard
import dev.yingzhou.app.ui.upgrade20261224.UiTokens20261224

internal fun descriptionText(raw: String): String = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()

/**
 * 播放下半区单流（优化41 重做）：头部一处说清 → 选集 → 演职/详情 → 推荐。
 *
 * 旧版难看根源是同一信息三处重复（行动条「正在播放」+ 横幅标题/集名 +
 * 本集卡），且视频区已有氛围背景、下方再压一张横幅图，简介在本集卡与
 * 详情区块各一份，每集卡还共用同一张剧照冒充单集图。新版删横幅、
 * 删本集卡、删行动条：海报小图 + 标题/元信息/评分/正在播放/简介
 * 在头部一次说清，收藏与找片源是带文字的行动钮；选集直接给可点
 * 预览窗（当前集恒在窗内），线路行并入选集区不再单独占一个标题。
 * 真实数据口径不变：无评分不画分、无简介不占位、不编造每集剧照。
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
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {},
    onSearchClick: () -> Unit = {},
    onOpenDetail: (() -> Unit)? = null,
    modifier: Modifier = Modifier) {
    val episodes = item.groups.getOrNull(group)?.episodes.orEmpty()
    val rawSource = item.subscriptionSite?.name?.takeIf { it.isNotBlank() }
        ?: item.pythonPath
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.of(
        rawSource, item.sourceKind.ifBlank { "自定义源" })
        .takeIf { rawSource.isNotBlank() && it != "自定义源" }.orEmpty()
    // 外部数据门只管外部评分/剧照/预告/评论/相关显隐；站点自带
    // 元信息、简介、演职、站点分恒显（真实数据不因类目被藏）。
    // 五形态骨架：元数据可信（已匹配 TMDB 且非跳过类目）才进丰富版，
    // 短剧/直播/音乐形态不走外部增强；外部区显隐认形态规格。
    val form = SkeletonWiring.formFor(
        item.vod.typeName, item.vod.vodClass, item.vod.contentType,
        item.vod.vodRemarks, item.sourceKind,
        metadataTrusted = detail.tmdbId > 0 &&
            !dev.yingzhou.app.recommendation.TitleDetailRules.shouldSkipTmdbMatch(
                item.vod.typeName, item.vod.vodClass,
                item.vod.contentType, item.vod.vodRemarks))
    val showExternal = SkeletonWiring.showsExternalMetadata(form)
    val badges = detailRatingBadges(detail.ratings)
        .filter { PlayerLowerPaneRules.ratingVisible(it.source, showExternal) }
    val page = dev.yingzhou.app.ui.YzSpace.page
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
        item(key = "title") {
            Column(Modifier.fillMaxWidth().padding(horizontal = page)
                .padding(top = 14.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    // 海报小图只作身份标识，不再横幅大图与视频区氛围层重复。
                    val poster = detail.poster.ifBlank { item.vod.vodPic }
                    Box(Modifier.size(width = 76.dp, height = 108.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center) {
                        if (poster.isNotBlank()) AsyncImage(poster, "${item.vod.vodName}海报",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize())
                        // 无封面兜底：标题版卡（标题排版+来源标识），不摆单字占位。
                        else TitleCoverCard(
                            MetadataFallback.titleCard(item.vod.vodName, sourceName),
                            modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.vod.vodName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val meta = PlayerLowerPaneRules.metaLine(listOf(
                            detailMetaLine(detail.year, detail.area, detail.genres,
                                detail.duration, item.vod.vodLang),
                            item.vod.typeName, item.vod.vodRemarks))
                        if (meta.isNotBlank()) Text(meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (badges.isNotEmpty()) BlindVeil(BlindSection.RATING,
                            identity = item.sourceId + "|" + item.vodId + "|" +
                                badges.joinToString(",") { it.source }) {
                            // 评分是文字层级不是徽章堆：来源弱、分数强，
                            // 无边框无圆点底，人数有真实数据才显示。
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                badges.forEach { badge ->
                                    val accent = ratingAccent(badge.source)
                                    Text(buildAnnotatedString {
                                        withStyle(SpanStyle(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                            append("${badge.source} ")
                                        }
                                        withStyle(SpanStyle(color = accent,
                                            fontWeight = FontWeight.Bold)) {
                                            append(detailRatingText(badge.score))
                                        }
                                        val count = detailRatingCountLabel(badge.count)
                                        if (count.isNotBlank()) withStyle(SpanStyle(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                                            append(" · $count")
                                        }
                                    }, style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1, softWrap = false)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary))
                            Text(PlayerLowerPaneRules.nowPlayingLabel(
                                    episodeName = episodes.getOrNull(episode)?.name.orEmpty(),
                                    groupName = if (item.groups.size > 1)
                                        item.groups.getOrNull(group)?.name.orEmpty() else "",
                                    sourceName = sourceName),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                // 行动钮带文字：旧版行动条只有图标，用户要猜；收藏态
                // 用填充底色 + 文字双通道，不只靠图标变色。
                Row(Modifier.fillMaxWidth().padding(top = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PlayerActionPill(
                        label = if (isFavorite) "已收藏" else "收藏",
                        glyph = if (isFavorite) "favorite-filled" else "favorite",
                        filled = isFavorite,
                        onClick = onToggleFavorite,
                        modifier = Modifier.weight(1f))
                    PlayerActionPill(
                        label = "找片源", glyph = "search", filled = false,
                        onClick = onSearchClick,
                        modifier = Modifier.weight(1f))
                    // 详情预览保留入口：点卡直达起播后，预览从这里进。
                    if (onOpenDetail != null) PlayerActionPill(
                        label = "详情预览", glyph = "info", filled = false,
                        onClick = onOpenDetail,
                        modifier = Modifier.weight(1f))
                }
                val overview = remember(detail.overview) {
                    descriptionText(detail.overview) }
                if (overview.isNotBlank()) {
                    var expanded by remember(item.vodId) { mutableStateOf(false) }
                    var overflowed by remember(overview) { mutableStateOf(false) }
                    BlindVeil(BlindSection.OVERVIEW, identity = overview,
                        modifier = Modifier.padding(top = 12.dp)) {
                        Column {
                            Text(overview,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.3f),
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = .86f),
                                maxLines = if (expanded) Int.MAX_VALUE else UiTokens20261224.SYNOPSIS_MAX_LINES,
                                overflow = TextOverflow.Ellipsis,
                                onTextLayout = { result ->
                                    if (!expanded && overflowed != result.hasVisualOverflow)
                                        overflowed = result.hasVisualOverflow
                                })
                            if (overflowed || expanded) Text(
                                if (expanded) "收起" else "展开简介",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable(role = Role.Button,
                                        onClickLabel = if (expanded) "收起简介" else "展开简介") {
                                        expanded = !expanded
                                    }
                                    .padding(top = 4.dp, bottom = 2.dp))
                        }
                    }
                }
            }
        }
        item(key = "episodes") {
            val useRows = EpisodeLayoutRules.useRows(episodes.map { it.name })
            val windowSize = PlayerLowerPaneRules.previewSize(useRows)
            // 选集一行骨架窗：当前集居中钳制，超容才露全部选集入口。
            val episodeWindow = SkeletonWiring.episodeWindow(
                episodes.size, episode, windowSize)
            val range = if (episodeWindow.endIndexExclusive > episodeWindow.startIndex)
                episodeWindow.startIndex until episodeWindow.endIndexExclusive
                else IntRange.EMPTY
            Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = page, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("选集", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(PlayerLowerPaneRules.episodeSectionSubtitle(
                                episodes.size, range),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (episodeWindow.showMoreEntry) TextButton(onClick = onAllEpisodes,
                        modifier = Modifier.heightIn(min = UiTokens20261224.MIN_TOUCH_DP.dp)) {
                        Text("全部选集")
                    }
                }
                // 线路并入选集区：切换线路即换下方集表，不再单独
                // 一个「线路」标题与选集标题上下堆叠。
                if (item.groups.size > 1) PlayerSourceRow(item.groups, group) { target ->
                    val urls = item.groups.getOrNull(target)?.episodes?.map { it.url }.orEmpty()
                    dev.yingzhou.app.player.PlaybackChainRules.nearestPlayable(urls, episode)
                        ?.let { onSelect(target, it) }
                }
                // 源横滑超容：全部线路面板入口（面板内线路行+选集同看）。
                if (SkeletonWiring.sourcePanelEntryVisible(item.groups.size)) {
                    TextButton(onClick = onAllEpisodes,
                        modifier = Modifier.padding(horizontal = page)
                            .heightIn(min = UiTokens20261224.MIN_TOUCH_DP.dp)) {
                        Text("全部线路 · 共 ${item.groups.size} 条")
                    }
                }
                when {
                    episodes.isEmpty() -> Text(
                        "这条线路没有剧集，可换一条线路或重新加载详情。",
                        Modifier.padding(horizontal = page, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    useRows -> Column(
                        Modifier.fillMaxWidth().padding(horizontal = page)
                            .padding(top = 4.dp)) {
                        range.forEach { index ->
                            val ep = episodes[index]
                            EpisodeRow(
                                index = index, name = ep.name,
                                selected = PlayerSkeleton.isCurrentEpisode(index, episode),
                                enabled = ep.url.isNotBlank(),
                                onClick = { onSelect(group, index) })
                            if (index != range.last) HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant
                                    .copy(alpha = .45f))
                        }
                    }
                    else -> BoxWithConstraints(
                        Modifier.fillMaxWidth().padding(horizontal = page)
                            .padding(top = 6.dp)) {
                        // 预览格比面板大一号（封顶 6 列）：下半区是
                        // 浏览面，面板才是长列表定位面，两处密度分工。
                        val columns = minOf(6, EpisodeLayoutRules.gridColumns(
                            availableWidthDp = maxWidth.value,
                            fontScale = LocalDensity.current.fontScale,
                            maxLabelLength = episodes.maxOfOrNull {
                                EpisodeLayoutRules.cellLabel(it.name, 0).length
                            } ?: 1))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            range.chunked(columns).forEach { rowIndices ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    rowIndices.forEach { index ->
                                        val ep = episodes[index]
                                        EpisodeCell(
                                            name = ep.name, index = index,
                                            selected = PlayerSkeleton.isCurrentEpisode(index, episode),
                                            enabled = ep.url.isNotBlank(),
                                            onClick = { onSelect(group, index) },
                                            modifier = Modifier.weight(1f))
                                    }
                                    repeat(columns - rowIndices.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "prev-next") {
            // 主操作槽：上下集大按钮（拇指区、边界禁用不消失、标签带集号）。
            val urls = episodes.map { it.url }
            val prevIndex = dev.yingzhou.app.player.PlaybackChainRules
                .stepPlayable(urls, episode, -1)
            val nextIndex = dev.yingzhou.app.player.PlaybackChainRules
                .stepPlayable(urls, episode, 1)
            val buttons = SkeletonWiring.prevNextButtons(prevIndex, nextIndex)
            if (episodes.size > 1) Row(
                Modifier.fillMaxWidth().padding(horizontal = page)
                    .padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { prevIndex?.let { onSelect(group, it) } },
                    enabled = buttons.prevEnabled,
                    modifier = Modifier.weight(1f)
                        .heightIn(min = buttons.heightDp.dp)) {
                    Text(buttons.prevLabel, maxLines = 1)
                }
                Button(
                    onClick = { nextIndex?.let { onSelect(group, it) } },
                    enabled = buttons.nextEnabled,
                    modifier = Modifier.weight(1f)
                        .heightIn(min = buttons.heightDp.dp)) {
                    Text(buttons.nextLabel, maxLines = 1)
                }
            }
        }
        // 演职恒显（站点名单也是真实数据）；剧照/预告/评论/相关
        // 是外部补齐分区，受 showExternal 门控，空数据自隐藏。
        // 简介已在头部，这里不再重复一份。
        item(key = "detail-sections") {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                DetailCastSection(
                    castWithDirectors(detail.cast, detail.directors),
                    title = "演职人员", onPerson = onPerson)
                if (showExternal) {
                    DetailStillsSection(detail.stills)
                    DetailTrailersSection(detail.trailers)
                    DetailCommentsSection(detail)
                    DetailRelatedSection(detail, onSearchTitle = onSearchTitle)
                }
            }
        }
        item(key = "recommendations") {
            PlayerRecommendationShelf(
                state = recommendations, opening = recommendationOpening,
                onRetry = onRetryRecommendations, onOpen = onOpenRecommendation,
                onLoadMore = onLoadMoreRecommendations)
        }
    }
}

/** 头部行动钮：图标 + 文字，收藏态填充，不靠猜图标。 */
@Composable
private fun PlayerActionPill(
    label: String, glyph: String, filled: Boolean,
    onClick: () -> Unit, modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (filled) colors.primaryContainer else Color.Transparent,
        contentColor = if (filled) colors.onPrimaryContainer else colors.onSurface,
        border = if (filled) null else androidx.compose.foundation.BorderStroke(
            1.dp, colors.outlineVariant),
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        Row(Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            Icon(dev.yingzhou.app.ui.appGlyph(glyph), contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (filled) colors.primary else colors.onSurfaceVariant)
            Spacer(Modifier.width(7.dp))
            Text(label, style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold, maxLines = 1)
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
    // 统一 12dp 圆角：旧船头形 30dp 大圆角在小海报上吃掉画面、
    // 与下半区其余圆角语言不一致。
    Surface(modifier.clip(RoundedCornerShape(12.dp)), color = MaterialTheme.colorScheme.surfaceVariant) {
        Box(contentAlignment = Alignment.Center) {
            if (vod.vodPic.isBlank()) Text(vod.vodName.ifBlank { "映舟" },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (vod.vodPic.isNotBlank()) AsyncImage(vod.vodPic, contentDescription = "${vod.vodName}封面",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}
