package dev.yingzhou.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.recommendation.EnrichedTitleDetail
import dev.yingzhou.app.recommendation.TitleDetailRules
import dev.yingzhou.app.recommendation.TmdbEpisodeInfo
import dev.yingzhou.app.ui.YzChip
import dev.yingzhou.app.ui.medialist.ShelfLayoutRules
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.YzMarqueeText
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.launch

// 作者：无聊
/**
 * 沉浸详情骨架（2026-12-23 起唯一默认骨架，见 DetailStyleRules）。
 *
 * 全屏背景海报+取色染信息区（优化58）、标题/徽章/完整简介成组、
 * 线路单 chip、集卡横滑行点卡播该集；排版与形状仍是映舟夜航
 * （船头形、眉题、来源色评分 chip、左对齐）。
 * TMDB 已匹配走 TMDB 集卡；未匹配/短剧同骨架，数据缺位留空：
 * 头图回退站点海报、元信息/简介用站点字段、选集走站源集卡横滑，
 * 评分等外部区不硬凑。只用真实数据，盲开评分走 BlindVeil 不泄分。
 */
private val immersiveBowPoster = dev.yingzhou.app.ui.YzShape.prowPoster
private val immersiveBowCard = dev.yingzhou.app.ui.YzShape.prowCard
private val immersiveBowChip = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.xs)

/**
 * 详情下半区左右留白（优化55）：宽屏/横屏内容收进 880dp 阅读宽
 * 居中，头图仍通栏出血；竖屏保持页面边距不变。
 */
@Composable
internal fun detailSidePadding(): Dp = ShelfLayoutRules.sidePaddingDp(
    LocalConfiguration.current.screenWidthDp,
    dev.yingzhou.app.ui.YzSpace.page.value.toInt(),
    ShelfLayoutRules.DETAIL_MAX_WIDTH_DP,
).dp

/**
 * 沉浸头部（优化58 路2 合并版）：委托共享 [ImmersiveTitleHeader]，
 * 与播放下半区同一套标题/徽章/简介；全屏背景海报+取色由调用方
 * [ImmersivePosterBackground] 铺满信息区，本组件不再自绘半屏头图、
 * 不再重复 54dp 小海报。内联播放时 hero 高为 0（视频已在顶部，
 * 不与播放区抢屏），只留标题/徽章/简介紧凑组。
 * 分型门：短剧/未匹配不显外部评分（站点分也不冒充），骨架不变。
 */
@Composable
internal fun ImmersiveDetailHeader(
    vod: Vod,
    detail: EnrichedTitleDetail,
    inlinePlaying: Boolean,
    onOpenDetail: () -> Unit,
    showExternal: Boolean = true,
    /** 当前线路真实集数（徽章「共N集」），0=未知不摆。 */
    episodeCount: Int = 0,
    overlay: @Composable () -> Unit,
) {
    val title = vod.vodName.ifBlank { detail.tmdbTitle }
    // 施工59 徽章行：豆瓣金/TMDB 玻璃/规格玻璃/状态蓝（DetailBadgeRules），
    // showExternal=false（短剧等跳过类目）只藏评分，规格/状态是站源
    // 真实字段照显；年份/类型/集数不再占徽章，挪进副信息行不丢。
    val ratingBadges = if (showExternal) detailRatingBadges(detail.ratings)
        else emptyList()
    val typeLabel = detail.genres.map { cleanDetailMeta(it) }
        .filter { it.isNotBlank() }.distinct().take(3)
        .joinToString(" / ")
        .ifBlank { cleanDetailMeta(vod.typeName) }
    val directors = detail.directors.map { cleanDetailMeta(it) }
        .filter { it.isNotBlank() }.distinct()
    // 九门式副行：完整日期 · 类型 · 集数…（居中），无完整日期退年份。
    val subLine = listOf(
        detail.releaseDate.ifBlank {
            detailYearLabel(detail.year.ifBlank { vod.vodYear }) },
        typeLabel,
        if (episodeCount > 1) "共 $episodeCount 集" else "",
        detailDurationLabel(detail.duration.ifBlank { vod.vodDuration }),
        cleanDetailMeta(vod.vodLang),
        if (directors.isNotEmpty())
            "导演：${directors.joinToString(" / ")}" else "",
    ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    val configuration = LocalConfiguration.current
    ImmersiveTitleHeader(
        title = title,
        originalTitle = detail.tmdbOriginalTitle,
        tagline = detail.tmdbTagline,
        badges = DetailBadgeRules.build(
            ratings = detail.ratings,
            qualitySources = listOf(vod.vodRemarks, vod.typeName, vod.vodName,
                vod.vodLang, vod.vodClass),
            remarks = vod.vodRemarks,
            externalAllowed = showExternal,
            area = detail.area.ifBlank { vod.vodArea },
            certification = detail.certification,
        ),
        subLine = subLine,
        overview = detail.overview,
        ratingBlindIdentity = if (ratingBadges.isEmpty()) "" else
            vod.vodId + "|" + ratingBadges.joinToString(",") { it.source },
        overviewBlindIdentity = detail.overview,
        // 全部资料入口只留行动行图标一处，简介下不再重复摆一枚。
        onOpenDetail = null,
        centered = true,
        heroHeightDp = if (inlinePlaying) 0 else
            ShelfLayoutRules.detailHeaderHeightDp(
                configuration.screenWidthDp, configuration.screenHeightDp),
        horizontalPadding = detailSidePadding(),
        overlay = overlay,
    )
}

/** 沉浸版线路单 chip：当前线路 · N集 ▾，点开现有选源面板（横滑 chips 退选集页）。 */
@Composable
internal fun ImmersiveSourceChip(
    groupName: String,
    episodeCount: Int,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clip(immersiveBowChip)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .40f))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = .45f),
                    immersiveBowChip)
                .clickable(role = Role.Button, onClickLabel = "切换播放线路") { onClick() }
                .heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                appGlyph("layers"), contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            // 长线路名单向跑马灯看完整，限宽不把展开钮挤出屏。
            YzMarqueeText(
                buildString {
                    append(groupName.ifBlank { "当前线路" })
                    if (episodeCount > 0) append(" · $episodeCount 集")
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(max = 240.dp),
            )
            Icon(
                appGlyph("expand"), contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 沉浸版剧集区：季 chips（多季才显）+ 区间 chips 锚点 + 集卡横滑行。
 * 点卡按 [DetailStyleRules.mapTmdbEpisode] 可信映射播该集；
 * 映射不可信只弹集详情并说明，不盲播。高亮/标记复用优化04 的
 * DetailPlaybackSyncRules 判定结果（调用方传入），本组件不另算一套。
 * 季集数据懒拉（panel.onVisible），不串起播链；加载中/失败给状态与重试，
 * 调用方在无季集数据时回退数字选集一行。
 */
@Composable
internal fun ImmersiveEpisodeSection(
    panel: SeasonPanel,
    backdrop: String,
    title: String = "",
    siteEpisodeNames: List<String>,
    /** 站源各集是否可播（与 siteEpisodeNames 同序）；空表=未知不禁用。 */
    sitePlayable: List<Boolean> = emptyList(),
    siteSeason: Int?,
    highlightEpisode: Int?,
    highlightTag: String?,
    resumeFraction: Float?,
    onPickSiteIndex: (Int) -> Unit,
    onOpenAllEpisodes: () -> Unit,
) {
    val season = panel.season
    val episodes = panel.episodes
    // 状态按片+季隔离：同季号换片不继承倒序、不残留上一部集详情弹窗。
    var descending by rememberSaveable(title, panel.season.seasonNumber) {
        mutableStateOf(false)
    }
    var viewing by remember(title, panel.season.seasonNumber) {
        mutableStateOf<TmdbEpisodeInfo?>(null)
    }
    val scope = rememberCoroutineScope()
    val rowState = rememberLazyListState()

    // 季/片变化都要重新触发懒拉：Unit 键下切季后新季可能永远不拉。
    LaunchedEffect(title, panel.season.seasonNumber) { panel.onVisible() }

    val total = episodes?.size ?: season.episodeCount
    Row(
        Modifier.fillMaxWidth().padding(
            start = detailSidePadding(),
            end = maxOf(4.dp, detailSidePadding() - 14.dp), top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (total > 0) "选集 · 共 $total 集" else "选集",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if ((episodes?.size ?: 0) > 1) TextButton(
            onClick = { descending = !descending },
            modifier = Modifier.heightIn(min = 40.dp),
        ) {
            Text(if (descending) "倒序" else "正序")
            Spacer(Modifier.width(4.dp))
            Icon(
                appGlyph("expand"), contentDescription = null,
                modifier = Modifier.size(16.dp).rotate(if (descending) 180f else 0f),
            )
        }
        TextButton(
            onClick = onOpenAllEpisodes,
            modifier = Modifier.heightIn(min = 40.dp),
        ) { Text("全部选集") }
    }

    if (panel.seasons.size > 1) LazyRow(
        contentPadding = PaddingValues(
            horizontal = detailSidePadding(), vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(panel.seasons, key = { it.seasonNumber }) { item ->
            val label = when {
                item.seasonNumber == 0 -> "特别篇"
                item.name.isNotBlank() &&
                    !item.name.equals("Season ${item.seasonNumber}", true) ->
                    item.name.trim()
                else -> "第 ${item.seasonNumber} 季"
            }
            YzChip(
                if (item.episodeCount > 0) "$label · ${item.episodeCount} 集" else label,
                selected = item.seasonNumber == season.seasonNumber,
                onClick = { panel.onSelect(item.seasonNumber) },
            )
        }
    }

    when {
        panel.failed -> Row(
            Modifier.fillMaxWidth().padding(
                horizontal = detailSidePadding(), vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "本季剧集资料加载失败，可用全部选集播",
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = panel.onRetry, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("重试")
            }
        }
        episodes == null -> Row(
            Modifier.fillMaxWidth().height(150.dp).padding(
                horizontal = detailSidePadding()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(
                "正在加载剧集资料…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        episodes.isEmpty() -> Text(
            "本季暂无剧集资料，可用全部选集播",
            Modifier.padding(
                horizontal = detailSidePadding(), vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        else -> {
            val ordered = remember(episodes, descending) {
                if (descending) episodes.reversed() else episodes
            }
            val ranges = DetailStyleRules.episodeRanges(ordered.size)
            if (ranges.isNotEmpty()) {
                // 标签用当前排序下实际集号（倒序首段是 24-15 不是 1-10）；
                // 高亮跟随首个可见集卡所在区间，不再恒不高亮。
                val orderedNumbers = remember(ordered) {
                    ordered.map { it.episodeNumber }
                }
                val firstVisible by remember(rowState) {
                    derivedStateOf {
                        rowState.layoutInfo.visibleItemsInfo
                            .firstOrNull()?.index ?: 0
                    }
                }
                val selectedRange = DetailStyleRules.selectedRangeIndex(
                    ranges, firstVisible)
                LazyRow(
                    contentPadding = PaddingValues(
                        horizontal = detailSidePadding(), vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(ranges, key = { _, range -> range.first }) { index, range ->
                        YzChip(
                            DetailStyleRules.rangeLabel(orderedNumbers, range),
                            selected = index == selectedRange,
                            onClick = {
                                scope.launch { rowState.animateScrollToItem(range.first) }
                            },
                        )
                    }
                }
            }
            // 续播/播放中集自动滚进视口（与站源集卡同口径），
            // 只在高亮集/排序变化时定位，手动横滑不被拽回。
            LaunchedEffect(highlightEpisode, descending, episodes) {
                val position = ordered.indexOfFirst { episode ->
                    DetailStyleRules.mapTmdbEpisode(
                        tmdbEpisodeNumber = episode.episodeNumber,
                        tmdbSeasonEpisodeCount = maxOf(
                            season.episodeCount, episodes.size),
                        seasonNumber = season.seasonNumber,
                        seasonCount = panel.seasons.size,
                        siteSeason = siteSeason,
                        siteEpisodeNames = siteEpisodeNames,
                    ) == highlightEpisode
                }
                if (position >= 0) rowState.scrollToItem(
                    DetailStyleRules.episodeCardScrollTarget(
                        position, ordered.size))
            }
            key(season.seasonNumber, descending) {
                LazyRow(
                    state = rowState,
                    contentPadding = PaddingValues(
                        horizontal = detailSidePadding(), vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(ordered, key = { it.episodeNumber }) { episode ->
                        val siteIndex = DetailStyleRules.mapTmdbEpisode(
                            tmdbEpisodeNumber = episode.episodeNumber,
                            tmdbSeasonEpisodeCount = maxOf(
                                season.episodeCount, episodes.size),
                            seasonNumber = season.seasonNumber,
                            seasonCount = panel.seasons.size,
                            siteSeason = siteSeason,
                            siteEpisodeNames = siteEpisodeNames,
                        )
                        val highlighted = siteIndex != null &&
                            siteIndex == highlightEpisode
                        // 映射到站源集但该集无地址：标不可播并禁用，
                        // 不做点了没反应的死键（长按仍可看简介）。
                        val playable = siteIndex == null ||
                            sitePlayable.getOrNull(siteIndex) != false
                        ImmersiveEpisodeCard(
                            episode = episode,
                            backdrop = backdrop,
                            title = title,
                            highlighted = highlighted,
                            enabled = playable,
                            tag = when {
                                !playable -> "不可播"
                                highlighted -> highlightTag
                                else -> null
                            },
                            progressFraction = if (highlighted) resumeFraction else null,
                            onClick = {
                                if (siteIndex != null) onPickSiteIndex(siteIndex)
                                else viewing = episode
                            },
                            onLongClick = { viewing = episode },
                        )
                    }
                }
            }
        }
    }

    viewing?.let { episode ->
        Dialog(onDismissRequest = { viewing = null }) {
            Surface(shape = immersiveBowCard, tonalElevation = 6.dp) {
                // 小高屏限高+内容滚动，按钮固定在底部始终可达
                // （旧版整列不可滚，长简介把按钮顶出屏外裁掉）。
                val maxDialogHeight =
                    (LocalConfiguration.current.screenHeightDp * 0.85f).dp
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxDialogHeight)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Column(
                    Modifier.weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                  ) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                            .clip(immersiveBowPoster)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        // 集详情只显真剧照；无 still 不拿 backdrop
                        // 冒充本集画面，露集号占位（优化58 路3）。
                        if (episode.still.isNotBlank()) DetailFallbackImage(
                            listOf(episode.still),
                            episode.name, Modifier.fillMaxSize(),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        ) else Text(
                            dev.yingzhou.app.ui.selection.EpisodeCardRules
                                .episodeCode(episode.episodeNumber),
                            fontFamily = FontFamily.Monospace, fontSize = DetailStyleRules.EPISODE_DIALOG_CODE_SP.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }
                    Text(
                        "第 ${episode.episodeNumber} 集" +
                            if (episode.name.isNotBlank()) " · ${episode.name}" else "",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    val metaLine = listOf(
                        episode.airDate,
                        detailMinutesLabel(episode.runtime),
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (metaLine.isNotBlank()) Text(
                        metaLine, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (episode.overview.isNotBlank()) Text(
                        plainOverview(episode.overview),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                    )
                    val mapped = DetailStyleRules.mapTmdbEpisode(
                        tmdbEpisodeNumber = episode.episodeNumber,
                        tmdbSeasonEpisodeCount = maxOf(
                            season.episodeCount, episodes?.size ?: 0),
                        seasonNumber = season.seasonNumber,
                        seasonCount = panel.seasons.size,
                        siteSeason = siteSeason,
                        siteEpisodeNames = siteEpisodeNames,
                    ) != null
                    Text(
                        if (mapped) "点集卡播放这一集，长按看简介。"
                        else "这一集与站源集号对不上，可在全部选集里手动选。",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (mapped)
                            MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.error,
                    )
                  }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { viewing = null },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("关闭") }
                        TextButton(
                            onClick = { viewing = null; onOpenAllEpisodes() },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text("去全部选集") }
                    }
                }
            }
        }
    }
}

/**
 * TMDB 集卡适配（优化58 路3）：卡面统一走 EpisodeStillCard，
 * 本处只把 TMDB 字段（真剧照/时长/播出日期）喂进去。
 * 无 still 时 backdrop 是多集共享图，不铺图冒充剧照，
 * 落集号氛围卡（四级降级见 EpisodeCardRules）。
 */
@Composable
private fun ImmersiveEpisodeCard(
    episode: TmdbEpisodeInfo,
    backdrop: String,
    title: String,
    highlighted: Boolean,
    tag: String?,
    progressFraction: Float?,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    dev.yingzhou.app.ui.selection.EpisodeStillCardFixed(
        episodeNumber = episode.episodeNumber,
        name = episode.name.ifBlank { "第 ${episode.episodeNumber} 集" },
        titleForAmbient = title,
        stillUrl = episode.still,
        posterUrl = backdrop,
        posterShared = true,
        highlighted = highlighted,
        tag = tag,
        runtimeLabel = if (episode.runtime > 0) {
            detailMinutesLabel(episode.runtime)
        } else {
            ""
        },
        // 时长已在集卡集号行右侧显示，meta 只留播出日期不重复。
        metaLine = episode.airDate,
        overview = episode.overview,
        onLongClick = onLongClick,
        progressFraction = progressFraction,
        enabled = enabled,
        onClick = onClick,
    )
}

/**
 * 站源集卡横滑（未匹配/短剧/无 TMDB 季集时与 TMDB 集卡同一组件）：
 * 无单集图不铺共享 backdrop 冒充剧照，落集号氛围卡（优化58 路3）；
 * 数字格只进「全部选集」面板，不再占详情首屏一行。
 * 高亮判定由调用方传入（DetailPlaybackSyncRules 同一口径），
 * 不可播集（无地址）整卡禁用并标「不可播」，不做死键。
 */
@Composable
internal fun SiteEpisodeCardSection(
    episodes: List<dev.yingzhou.app.data.Episode>,
    stillUrl: String,
    highlightEpisode: Int?,
    highlightTag: String?,
    title: String = "",
    resumeFraction: Float? = null,
    onPick: (Int) -> Unit,
    onOpenAllEpisodes: () -> Unit,
) {
    var descending by rememberSaveable(title, episodes.size) { mutableStateOf(false) }
    val ordered = remember(episodes, descending) {
        val indices = episodes.indices.toList()
        if (descending) indices.reversed() else indices
    }
    val rowState = rememberLazyListState()
    // 高亮集变化（自动下一集/续播定位）时把集卡滚进视口，手动横滑不被拽回：
    // 只在高亮索引本身变化时定位一次。
    LaunchedEffect(highlightEpisode, descending) {
        val position = ordered.indexOf(highlightEpisode ?: -1)
        if (position >= 0) {
            rowState.scrollToItem(
                DetailStyleRules.episodeCardScrollTarget(position, ordered.size))
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(
            start = detailSidePadding(),
            end = maxOf(4.dp, detailSidePadding() - 14.dp), top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "选集 · 共 ${episodes.size} 集",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (episodes.size > 1) TextButton(
            onClick = { descending = !descending },
            modifier = Modifier.heightIn(min = 40.dp),
        ) {
            Text(if (descending) "倒序" else "正序")
            Spacer(Modifier.width(4.dp))
            Icon(
                appGlyph("expand"), contentDescription = null,
                modifier = Modifier.size(16.dp).rotate(if (descending) 180f else 0f),
            )
        }
        TextButton(
            onClick = onOpenAllEpisodes,
            modifier = Modifier.heightIn(min = 40.dp),
        ) { Text("全部选集") }
    }
    if (episodes.isEmpty()) {
        Text(
            "这条线路没有剧集，可换一条线路或重新加载详情。",
            Modifier.padding(
                horizontal = detailSidePadding(), vertical = 10.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    key(descending) {
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(
                horizontal = detailSidePadding(), vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(ordered, key = { it }) { index ->
                val episode = episodes[index]
                val highlighted = index == highlightEpisode
                val playable = episode.url.isNotBlank()
                SiteEpisodeCard(
                    index = index,
                    name = episode.name.trim().ifBlank { "第 ${index + 1} 集" },
                    stillUrl = stillUrl,
                    title = title,
                    sharedPoster = episodes.size > 1,
                    progressFraction = if (highlighted) resumeFraction else null,
                    highlighted = highlighted,
                    tag = when {
                        !playable -> "不可播"
                        highlighted -> highlightTag
                        else -> null
                    },
                    enabled = playable,
                    onClick = { onPick(index) },
                )
            }
        }
    }
}

/**
 * 站源集卡适配（优化58 路3）：站源无单集图，[stillUrl] 实际是
 * backdrop/海报共享图——多集时不铺图冒充剧照，落集号氛围卡；
 * 单集时海报作氛围底（压暗+大集号）。卡面与 TMDB/播放页同一组件。
 */
@Composable
private fun SiteEpisodeCard(
    index: Int,
    name: String,
    stillUrl: String,
    title: String,
    sharedPoster: Boolean,
    progressFraction: Float?,
    highlighted: Boolean,
    tag: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    dev.yingzhou.app.ui.selection.EpisodeStillCardFixed(
        episodeNumber = index + 1,
        name = name,
        titleForAmbient = title,
        posterUrl = stillUrl,
        posterShared = sharedPoster,
        highlighted = highlighted,
        tag = tag,
        progressFraction = progressFraction,
        enabled = enabled,
        onClick = onClick,
    )
}
