package dev.yingzhou.app.ui.player

import android.text.Html
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import dev.yingzhou.app.ui.detail.ImmersiveHeaderRules
import dev.yingzhou.app.ui.detail.ImmersivePosterBackground
import dev.yingzhou.app.ui.detail.ImmersiveTitleHeader
import dev.yingzhou.app.ui.detail.cleanDetailMeta
import dev.yingzhou.app.ui.detail.detailDurationLabel
import dev.yingzhou.app.ui.detail.detailRatingBadges
import dev.yingzhou.app.ui.detail.detailRatingCountLabel
import dev.yingzhou.app.ui.detail.detailRatingText
import dev.yingzhou.app.ui.upgrade20261224.PlayerSkeleton
import dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
import dev.yingzhou.app.ui.upgrade20261224.UiTokens20261224
import dev.yingzhou.app.ui.YzMarqueeText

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
    episodeInfos: dev.yingzhou.app.ui.detail.TmdbEpisodeInfos =
        dev.yingzhou.app.ui.detail.TmdbEpisodeInfos(),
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
    // 优化58 路2：播放下半区与详情共用沉浸头部（标题/徽章/完整简介），
    // 全屏背景海报+取色染信息区，删 76x108 重复小海报与第二套头部。
    ImmersivePosterBackground(
        candidates = dev.yingzhou.app.recommendation.TitleDetailRules
            .imageCandidates(detail.backdrop, item.vod.vodBackdrop,
                detail.poster, item.vod.vodPic),
        title = item.vod.vodName,
        modifier = modifier,
    ) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
        item(key = "title") {
            // 徽章都显示：全部评分来源逐枚（豆瓣/TMDB/站点各标来源）。
            val ratingLabels = badges.map { badge ->
                val count = detailRatingCountLabel(badge.count)
                "${badge.source} ${detailRatingText(badge.score)}" +
                    if (count.isNotBlank()) " · $count" else ""
            }
            val typeLabel = detail.genres.map { cleanDetailMeta(it) }
                .filter { it.isNotBlank() }.distinct().take(2)
                .joinToString(" / ")
                .ifBlank { cleanDetailMeta(item.vod.typeName) }
            val directors = detail.directors.map { cleanDetailMeta(it) }
                .filter { it.isNotBlank() }.distinct()
            ImmersiveTitleHeader(
                title = item.vod.vodName,
                originalTitle = detail.tmdbOriginalTitle,
                tagline = detail.tmdbTagline,
                badges = ImmersiveHeaderRules.buildBadges(
                    year = detail.year.ifBlank { item.vod.vodYear },
                    typeLabel = typeLabel,
                    episodeCount = episodes.size,
                    ratingLabel = null,
                    ratingLabels = ratingLabels,
                    area = detail.area.ifBlank { item.vod.vodArea },
                    qualitySources = listOf(
                        item.vod.vodRemarks, item.vod.typeName,
                        item.vod.vodName, item.vod.vodLang, item.vod.vodClass,
                        item.groups.getOrNull(group)?.name.orEmpty(),
                        episodes.getOrNull(episode)?.name.orEmpty()),
                    remarks = item.vod.vodRemarks,
                ),
                subLine = listOf(
                    detailDurationLabel(
                        detail.duration.ifBlank { item.vod.vodDuration }),
                    cleanDetailMeta(item.vod.vodLang),
                    if (directors.isNotEmpty())
                        "导演：${directors.joinToString(" / ")}" else "",
                ).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                nowPlaying = PlayerLowerPaneRules.nowPlayingLabel(
                    episodeName = episodes.getOrNull(episode)?.name.orEmpty(),
                    groupName = if (item.groups.size > 1)
                        item.groups.getOrNull(group)?.name.orEmpty() else "",
                    sourceName = sourceName),
                overview = detail.overview,
                ratingBlindIdentity = if (badges.isEmpty()) "" else
                    item.sourceId + "|" + item.vodId + "|" +
                        badges.joinToString(",") { it.source },
                overviewBlindIdentity = detail.overview,
                horizontalPadding = page,
                actions = {
                    // 行动钮带文字：收藏态填充底色+文字双通道，不靠猜图标。
                    Row(Modifier.fillMaxWidth(),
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
                        // 哥哥 2026-12-26：详情预览、分享键删除，
                        // 行动行只留收藏/找片源。
                    }
                },
            )
        }
        // 优化58 路3：下半区选集与详情/弹层同一剧照卡横滑，
        // 不再数字格预览窗；无单集图落集号氛围卡（共享海报不冒充）。
        // 单集且单线路（电影）整区隐藏，不摆空选集；多线路时保留
        // 线路切换。全部选集进统一弹层（分段/倒序/紧凑密度）。
        item(key = "episodes") {
            PlayerSourceEpisodeSection(item, detail, group, episode, onSelect, onAllEpisodes, episodeInfos)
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
        // 定版顺序末段：豆瓣评论在推荐之后（选集→演职→剧照预告→推荐→评论）。
        if (showExternal) item(key = "comments") {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                DetailCommentsSection(detail, showEmpty = true, heading = "豆瓣评论")
            }
        }
    }
    }
}

/**
 * 播放源 + 选集：线路行并入选集区、
 * 剧照卡横滑（当前集自动滚入视口）、全部选集/全部线路入口、上下集
 * 大按钮。
 * 单集单线路整区隐藏；多线路保留线路切换。
 */
@Composable
internal fun PlayerSourceEpisodeSection(
    item: PlaybackItem, detail: EnrichedTitleDetail, group: Int, episode: Int,
    onSelect: (Int, Int) -> Unit, onAllEpisodes: () -> Unit,
    episodeInfos: dev.yingzhou.app.ui.detail.TmdbEpisodeInfos =
        dev.yingzhou.app.ui.detail.TmdbEpisodeInfos(),
) {
    val episodes = item.groups.getOrNull(group)?.episodes.orEmpty()
    val page = dev.yingzhou.app.ui.YzSpace.page
    if (PlayerInterfaceStyleRules.episodeSectionVisible(episodes.size, item.groups.size)) {
            // 选集区底衬：文字不压背景人脸，与演职区同口径。
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)
                .background(Color.Black.copy(alpha = .30f))
                .padding(vertical = 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = page, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("选集", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                        YzMarqueeText(PlayerLowerPaneRules.episodeSectionSubtitle(
                                episodes.size,
                                if (episodes.isEmpty()) IntRange.EMPTY
                                else 0 until episodes.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth())
                    }
                    if (episodes.size > 1) TextButton(onClick = onAllEpisodes,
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
                if (episodes.isEmpty()) {
                    Text(
                        "这条线路没有剧集，可换一条线路或重新加载详情。",
                        Modifier.padding(horizontal = page, vertical = 10.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    val rowState = androidx.compose.foundation.lazy
                        .rememberLazyListState()
                    // 当前集变化（自动下一集/切集）把集卡滚进视口；
                    // 只在集索引变化时定位，手动横滑不被拽回。
                    LaunchedEffect(episode, group, episodes.size) {
                        if (episode in episodes.indices) {
                            rowState.scrollToItem(
                                (episode - 1).coerceAtLeast(0))
                        }
                    }
                    androidx.compose.foundation.lazy.LazyRow(
                        state = rowState,
                        contentPadding = PaddingValues(
                            horizontal = page, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(episodes.size, key = { it }) { index ->
                            val ep = episodes[index]
                            val isCurrent = PlayerSkeleton
                                .isCurrentEpisode(index, episode)
                            dev.yingzhou.app.ui.selection
                                .EpisodeStillCardFixed(
                                    episodeNumber = index + 1,
                                    name = episodeInfos.infos[index]?.title?.ifBlank { ep.name } ?: ep.name,
                                    titleForAmbient = item.vod.vodName,
                                    posterUrl = detail.backdrop.ifBlank {
                                        detail.poster.ifBlank {
                                            item.vod.vodPic } },
                                    stillUrl = episodeInfos.infos[index]?.stillUrl.orEmpty(),
                                    overview = episodeInfos.infos[index]?.overview.orEmpty(),
                                    metaLine = listOf(episodeInfos.infos[index]?.airDateLabel.orEmpty(), episodeInfos.infos[index]?.runtimeLabel.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                                    posterShared = episodes.size > 1,
                                    highlighted = isCurrent,
                                    tag = when {
                                        ep.url.isBlank() -> "不可播"
                                        isCurrent -> "播放中"
                                        else -> null
                                    },
                                    enabled = ep.url.isNotBlank(),
                                    onClick = { onSelect(group, index) },
                                )
                        }
                    }
                }
            }
            // 主操作槽：上下集大按钮（拇指区、边界禁用不消失、标签带集号）。
            val urls = episodes.map { it.url }
            val prevIndex = dev.yingzhou.app.player.PlaybackChainRules
                .stepPlayable(urls, episode, -1)
            val nextIndex = dev.yingzhou.app.player.PlaybackChainRules
                .stepPlayable(urls, episode, 1)
            val buttons = SkeletonWiring.prevNextButtons(prevIndex, nextIndex)
            // 上下集正常大小（哥哥真机判下一集大蓝块）：44dp 高、
            // 紧凑字号，底衬内与选集同区。
            if (episodes.size > 1) Row(
                Modifier.fillMaxWidth()
                    .background(Color.Black.copy(alpha = .30f))
                    .padding(horizontal = page, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { prevIndex?.let { onSelect(group, it) } },
                    enabled = buttons.prevEnabled,
                    shape = dev.yingzhou.app.ui.YzShape.prowControl,
                    modifier = Modifier.weight(1f)
                        .heightIn(min = 48.dp)) {
                    YzMarqueeText(buttons.prevLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                }
                Button(
                    onClick = { nextIndex?.let { onSelect(group, it) } },
                    enabled = buttons.nextEnabled,
                    shape = dev.yingzhou.app.ui.YzShape.prowControl,
                    modifier = Modifier.weight(1f)
                        .heightIn(min = 48.dp)) {
                    YzMarqueeText(buttons.nextLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth())
                }
            }
    }
}

/** 头部行动钮：图标 + 文字，收藏态填充，不靠猜图标。 */
@Composable
internal fun PlayerActionPill(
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
            // 海报 Fit 完整显示不裁片名，空边走容器底。
            if (vod.vodPic.isNotBlank()) AsyncImage(vod.vodPic, contentDescription = "${vod.vodName}封面",
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}
