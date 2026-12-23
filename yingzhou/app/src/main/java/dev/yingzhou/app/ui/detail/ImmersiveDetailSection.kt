package dev.yingzhou.app.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.shadow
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
import kotlinx.coroutines.launch

// 作者：无聊
/**
 * 沉浸详情骨架（2026-12-23 起唯一默认骨架，见 DetailStyleRules）。
 *
 * 半屏 backdrop 渐变溶底+大标题压下沿、元信息/评分/简介上首屏、
 * 线路单 chip、集卡横滑行点卡播该集；排版与形状仍是映舟夜航
 * （船头形、眉题、来源色评分 chip、左对齐）。
 * TMDB 已匹配走 TMDB 集卡；未匹配/短剧同骨架，数据缺位留空：
 * 头图回退站点海报、元信息/简介用站点字段、选集走站源集卡横滑，
 * 评分等外部区不硬凑。只用真实数据，盲开评分走 BlindVeil 不泄分。
 */
private val immersiveBowPoster = RoundedCornerShape(
    topStart = 6.dp, topEnd = 30.dp, bottomEnd = 6.dp, bottomStart = 30.dp)
private val immersiveBowCard = RoundedCornerShape(
    topStart = 26.dp, topEnd = 8.dp, bottomEnd = 26.dp, bottomStart = 8.dp)
private val immersiveBowChip = RoundedCornerShape(
    topStart = 16.dp, topEnd = 5.dp, bottomEnd = 16.dp, bottomStart = 5.dp)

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
 * 沉浸头图 + 首屏资料块。
 * [inlinePlaying]=true 时顶部已是视频，不再叠海报头图（不与播放区抢屏、
 * 不重复大播放键），只留标题/元信息/评分/简介紧凑块；overlay 由调用方
 * 放返回/搜同名/形式切换玻璃钮。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImmersiveDetailHeader(
    vod: Vod,
    detail: EnrichedTitleDetail,
    inlinePlaying: Boolean,
    onOpenDetail: () -> Unit,
    // 分型门：短剧/未匹配不显外部评分（站点分也不冒充），骨架不变。
    showExternal: Boolean = true,
    overlay: @Composable () -> Unit,
) {
    val surface = MaterialTheme.colorScheme.surface
    val badges = if (showExternal) detailRatingBadges(detail.ratings)
        else emptyList()
    val meta = detailMetaLine(
        detail.year, detail.area, detail.genres, detail.duration, vod.vodLang)
    val title = vod.vodName.ifBlank { detail.tmdbTitle }
    // 头图亮度自适应（原夜航头图口径迁入）：亮图上返回钮走浅玻璃+深图标。
    val headerOnLight = rememberDetailHeaderOnLight(
        detail.backdrop.ifBlank { detail.poster.ifBlank { vod.vodPic } })
    Column(Modifier.fillMaxWidth()) {
        if (!inlinePlaying) {
            val configuration = LocalConfiguration.current
            val headerHeight = ShelfLayoutRules.detailHeaderHeightDp(
                configuration.screenWidthDp, configuration.screenHeightDp).dp
            Box(Modifier.fillMaxWidth().height(headerHeight)) {
                when {
                    detail.backdrop.isNotBlank() -> DetailFallbackImage(
                        TitleDetailRules.imageCandidates(
                            detail.backdrop, detail.poster, vod.vodPic),
                        "${title}剧照大图", Modifier.fillMaxSize(),
                    )
                    detail.poster.isNotBlank() || vod.vodPic.isNotBlank() ->
                        DetailFallbackImage(
                            TitleDetailRules.imageCandidates(
                                detail.poster, vod.vodPic, detail.backdrop),
                            "${title}海报背景", Modifier.fillMaxSize(),
                        )
                    else -> Box(
                        Modifier.fillMaxSize().background(
                            Brush.verticalGradient(listOf(
                                MaterialTheme.colorScheme.surfaceVariant, surface))))
                }
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .42f),
                            .30f to Color.Transparent,
                            .68f to surface.copy(alpha = .45f),
                            .90f to surface.copy(alpha = .88f),
                            1f to surface,
                        )))
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalDetailHeaderOnLight provides headerOnLight) { overlay() }
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(
                            horizontal = detailSidePadding(),
                            vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Text(
                            "YZ · CINEMA", fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp, letterSpacing = 2.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Box(
                            Modifier.width(26.dp).height(2.dp).rotate(-18f)
                                .clip(immersiveBowChip)
                                .background(
                                    MaterialTheme.colorScheme.primary.copy(alpha = .65f)))
                        // 优化10：备注玻璃 chip 与夜航版同语言，不再平涂粉。
                        if (cleanDetailMeta(vod.vodRemarks).isNotBlank()) Row(
                            Modifier.clip(immersiveBowChip)
                                .background(Color.Black.copy(alpha = .42f))
                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .55f), immersiveBowChip)
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.size(6.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary))
                            Text(
                                vod.vodRemarks.trim(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        title, fontSize = 32.sp, lineHeight = 38.sp,
                        letterSpacing = (-.4).sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    if (detail.tmdbOriginalTitle.isNotBlank() &&
                        detail.tmdbOriginalTitle != title
                    ) Text(
                        detail.tmdbOriginalTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            androidx.compose.runtime.CompositionLocalProvider(
                LocalDetailHeaderOnLight provides headerOnLight) { overlay() }
            Text(
                title,
                Modifier.padding(
                    horizontal = detailSidePadding(), vertical = 4.dp),
                fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        // 小海报身份锚 + 元信息/双评分：无 backdrop 时靠海报撑，
        // 评分带人数、来源分开标注，盲开同步遮。
        Row(
            Modifier.fillMaxWidth().padding(
                horizontal = detailSidePadding(), vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            val posterCandidates = TitleDetailRules.imageCandidates(
                detail.poster, vod.vodPic, detail.backdrop)
            if (posterCandidates.isNotEmpty()) Box(
                Modifier.width(54.dp).aspectRatio(2f / 3f)
                    .shadow(10.dp, immersiveBowPoster, clip = false)
                    .clip(immersiveBowPoster)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = .45f),
                        immersiveBowPoster),
                contentAlignment = Alignment.Center,
            ) {
                // 优化09：同夜航版，有候选不垫占位字防叠字重影。
                if (posterCandidates.isEmpty()) Text(
                    title.ifBlank { "映舟" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                DetailFallbackImage(
                    posterCandidates, "${title}海报", Modifier.fillMaxSize())
            }
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                // 优化10：元信息最多两行，与夜航版同口径。
                if (meta.isNotBlank()) Text(
                    meta, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (badges.isNotEmpty()) BlindVeil(
                    BlindSection.RATING,
                    identity = vod.vodId + "|" +
                        badges.joinToString(",") { it.source },
                ) {
                    // 双徽章窄卡放不下时整枚换行，不互相挤压截断；
                    // 来源+分数不省略，人数才允许省略（见下拆分）。
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        badges.forEach { badge ->
                            val accent = ratingAccent(badge.source)
                            Row(
                                Modifier.clip(immersiveBowChip)
                                    .background(accent.copy(alpha = .16f))
                                    .border(1.dp, accent.copy(alpha = .55f),
                                        immersiveBowChip)
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    Modifier.size(6.dp).clip(CircleShape)
                                        .background(accent))
                                Text(
                                    "${badge.source} ${detailRatingText(badge.score)}",
                                    fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold, color = accent,
                                    maxLines = 1, softWrap = false,
                                )
                                val countLabel =
                                    detailRatingCountLabel(badge.count)
                                if (countLabel.isNotBlank()) Text(
                                    "· $countLabel",
                                    fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold, color = accent,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                val directors = detail.directors.map { cleanDetailMeta(it) }
                    .filter { it.isNotBlank() }.distinct()
                if (directors.isNotEmpty()) Text(
                    "导演：${directors.joinToString(" / ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (detail.tmdbTagline.isNotBlank()) Text(
            detail.tmdbTagline.trim(),
            Modifier.padding(horizontal = detailSidePadding()),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val overview = remember(detail.overview) { plainOverview(detail.overview) }
        if (overview.isNotBlank()) {
            var expanded by remember(overview) { mutableStateOf(false) }
            BlindVeil(BlindSection.OVERVIEW, identity = overview) {
                Column(
                    Modifier.fillMaxWidth().padding(
                        horizontal = detailSidePadding(), vertical = 6.dp),
                ) {
                    Text(
                        overview.trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f),
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier.heightIn(min = 48.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        ) {
                            Text(if (expanded) "收起简介" else "展开简介")
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                appGlyph("expand"), contentDescription = null,
                                Modifier.size(16.dp)
                                    .rotate(if (expanded) 180f else 0f),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TextButton(
                            onClick = onOpenDetail,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                appGlyph("info"), contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("全部资料")
                        }
                    }
                }
            }
        }
    }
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
            Text(
                buildString {
                    append(groupName.ifBlank { "当前线路" })
                    if (episodeCount > 0) append(" · $episodeCount 集")
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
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
    siteEpisodeNames: List<String>,
    siteSeason: Int?,
    highlightEpisode: Int?,
    highlightTag: String?,
    resumeFraction: Float?,
    onPickSiteIndex: (Int) -> Unit,
    onOpenAllEpisodes: () -> Unit,
) {
    val season = panel.season
    val episodes = panel.episodes
    var descending by rememberSaveable(panel.season.seasonNumber) {
        mutableStateOf(false)
    }
    var viewing by remember(panel.season.seasonNumber) {
        mutableStateOf<TmdbEpisodeInfo?>(null)
    }
    val scope = rememberCoroutineScope()
    val rowState = rememberLazyListState()

    LaunchedEffect(Unit) { panel.onVisible() }

    val total = episodes?.size ?: season.episodeCount
    Row(
        Modifier.fillMaxWidth().padding(
            start = detailSidePadding(),
            end = maxOf(4.dp, detailSidePadding() - 14.dp), top = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (total > 0) "剧集 · 共 $total 集" else "剧集",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if ((episodes?.size ?: 0) > 1) TextButton(
            onClick = { descending = !descending },
            modifier = Modifier.heightIn(min = 48.dp),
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
            modifier = Modifier.heightIn(min = 48.dp),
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
                        ImmersiveEpisodeCard(
                            episode = episode,
                            backdrop = backdrop,
                            highlighted = highlighted,
                            tag = if (highlighted) highlightTag else null,
                            progressFraction = if (highlighted) resumeFraction else null,
                            onClick = {
                                if (siteIndex != null) onPickSiteIndex(siteIndex)
                                else viewing = episode
                            },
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
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        DetailFallbackImage(
                            listOf(episode.still, backdrop),
                            episode.name, Modifier.fillMaxSize(),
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
                    Text(
                        "本线路集号与 TMDB 对不上，未自动播放，避免播错集；" +
                            "可在全部选集里手动选这一集。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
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

@Composable
private fun ImmersiveEpisodeCard(
    episode: TmdbEpisodeInfo,
    backdrop: String,
    highlighted: Boolean,
    tag: String?,
    progressFraction: Float?,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier.width(ShelfLayoutRules.episodeCardWidthDp(
                LocalConfiguration.current.screenWidthDp, tmdb = true).dp)
            .clip(immersiveBowCard)
            .background(
                if (highlighted) primary.copy(alpha = .14f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .45f))
            .border(
                if (highlighted) 1.5.dp else 1.dp,
                if (highlighted) primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f),
                immersiveBowCard)
            .semantics { this.selected = highlighted }
            .clickable(
                role = Role.Button,
                onClickLabel = "播放第 ${episode.episodeNumber} 集",
            ) { onClick() }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(immersiveBowPoster)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            DetailFallbackImage(
                listOf(episode.still, backdrop),
                episode.name.ifBlank { "第 ${episode.episodeNumber} 集剧照" },
                Modifier.fillMaxSize(),
            )
            Text(
                "E%02d".format(episode.episodeNumber),
                fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                    .clip(immersiveBowChip).background(Color.Black.copy(alpha = .58f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            if (episode.runtime > 0) Text(
                detailMinutesLabel(episode.runtime),
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                    .clip(immersiveBowChip).background(Color.Black.copy(alpha = .58f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            if (!tag.isNullOrBlank()) Text(
                tag,
                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .clip(immersiveBowChip).background(primary)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            if (progressFraction != null) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .height(4.dp).background(Color.Black.copy(alpha = .45f)),
            ) {
                Box(
                    Modifier.fillMaxWidth(progressFraction).height(4.dp)
                        .background(primary))
            }
        }
        Text(
            episode.name.ifBlank { "第 ${episode.episodeNumber} 集" },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 40.dp),
        )
        if (episode.airDate.isNotBlank()) Text(
            episode.airDate,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/**
 * 站源集卡横滑（未匹配/短剧/无 TMDB 季集时与 TMDB 集卡同骨架）：
 * 剧照位回退 backdrop/海报，E 编号+集名+高亮标记，点卡直播该集；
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
    onPick: (Int) -> Unit,
    onOpenAllEpisodes: () -> Unit,
) {
    var descending by rememberSaveable(episodes.size) { mutableStateOf(false) }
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
            modifier = Modifier.heightIn(min = 48.dp),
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
            modifier = Modifier.heightIn(min = 48.dp),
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

@Composable
private fun SiteEpisodeCard(
    index: Int,
    name: String,
    stillUrl: String,
    highlighted: Boolean,
    tag: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    Column(
        Modifier.width(ShelfLayoutRules.episodeCardWidthDp(
                LocalConfiguration.current.screenWidthDp, tmdb = false).dp)
            .clip(immersiveBowCard)
            .background(
                if (highlighted) primary.copy(alpha = .14f)
                else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .45f))
            .border(
                if (highlighted) 1.5.dp else 1.dp,
                if (highlighted) primary
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f),
                immersiveBowCard)
            .semantics { this.selected = highlighted }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClickLabel = "播放$name",
            ) { onClick() }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                .clip(immersiveBowPoster)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (stillUrl.isNotBlank()) DetailFallbackImage(
                listOf(stillUrl), "${name}剧照", Modifier.fillMaxSize())
            else Text(
                "E%02d".format(index + 1),
                fontFamily = FontFamily.Monospace, fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "E%02d".format(index + 1),
                fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                    .clip(immersiveBowChip).background(Color.Black.copy(alpha = .58f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            if (!tag.isNullOrBlank()) Text(
                tag,
                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .clip(immersiveBowChip)
                    .background(if (enabled) primary
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            )
            if (highlighted && enabled) Icon(
                appGlyph("play-circle"), contentDescription = null,
                modifier = Modifier.size(30.dp),
                tint = Color.White,
            )
        }
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .6f),
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 40.dp),
        )
    }
}
