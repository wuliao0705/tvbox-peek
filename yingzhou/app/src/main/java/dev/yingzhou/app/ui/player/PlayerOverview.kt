package dev.yingzhou.app.ui.player

import android.text.Html
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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
import dev.yingzhou.app.ui.detail.TitleDetailHeader
import dev.yingzhou.app.ui.detail.TitleDetailSections
import dev.yingzhou.app.ui.detail.detailRatingBadges
import dev.yingzhou.app.ui.detail.detailRatingText
import dev.yingzhou.app.ui.detail.ratingAccent

internal fun descriptionText(raw: String): String = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()

/**
 * 播放页信息区（豆瓣样式详情与播放同页）：
 * 大图头图 + 海报标题评分 → 播放源/选集 → 简介/演员/剧照/预告/短评/相关推荐。
 * detail 先为站点数据、外部补齐到达后替换；补齐失败不影响选集与播放。
 */
@Composable
internal fun PlayerOverview(item: PlaybackItem, detail: EnrichedTitleDetail, group: Int, episode: Int,
    onSelect: (Int, Int) -> Unit, onAllEpisodes: () -> Unit,
    onSearchTitle: (String) -> Unit = {},
    onOpenDetail: () -> Unit = {},
    onPerson: ((dev.yingzhou.app.recommendation.CastMember) -> Unit)? = null,
    modifier: Modifier = Modifier) {
    val episodes = item.groups.getOrNull(group)?.episodes.orEmpty()
    val sourceName = dev.yingzhou.app.data.FriendlySourceName.of(
        item.subscriptionSite?.name?.takeIf { it.isNotBlank() } ?: item.pythonPath,
        item.sourceKind.ifBlank { "自定义源" })
    // 优化09：独立播放页（关内联/历史续播/直播直达）下半区与详情页
    // 同一套呈现——评分进首屏、简介/演职/剧照/预告/短评进滚动区，
    // 不再只藏 ⓘ 弹层；线路/选集仍全页各一处，不与详情重复。
    // 详情补齐由 PlayerInfoPane 并行加载（rememberTitleDetail），
    // 不串起播链；未匹配/跳过类目只留简介，不硬凑评分演职。
    val context = LocalContext.current.applicationContext
    val detailStyle = remember(context) {
        dev.yingzhou.app.recommendation.DiscoverPreferences(context).read().detailStyle
    }
    val showExternal = detail.tmdbId > 0 &&
        !dev.yingzhou.app.recommendation.TitleDetailRules.shouldSkipTmdbMatch(
            item.vod.typeName, item.vod.vodClass,
            item.vod.contentType, item.vod.vodRemarks)
    val immersive = detailStyle ==
        dev.yingzhou.app.recommendation.DetailStyle.IMMERSIVE && showExternal
    val badges = if (showExternal) detailRatingBadges(detail.ratings) else emptyList()
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp + dev.yingzhou.app.ui.LocalBottomBarClearance.current)) {
        item(key = "now") {
            Column(Modifier.fillMaxWidth()) {
                // 沉浸版：背景横幅+大标题压下沿，与详情页沉浸头图同语言；
                // 夜航版：紧凑标题行。视频在上方，下方不重复大播放键。
                val banner = if (immersive) {
                    detail.backdrop.ifBlank { detail.poster.ifBlank { item.vod.vodPic } }
                } else ""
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
                // 07：剧照+简介整卡可点开详情弹层（i 键保留）。
                .clickable(role = Role.Button, onClickLabel = "查看详情") { onOpenDetail() }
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
                        // 07：简介文字可点展开/收起（内层点击优先于整卡）。
                        modifier = Modifier.padding(top = 3.dp)
                            .minimumInteractiveComponentSize()
                            .clickable(role = Role.Button,
                                onClickLabel = if (overviewExpanded) "收起简介" else "展开简介") {
                                overviewExpanded = !overviewExpanded
                            })
                }
            }
        }
        if (item.groups.size > 1) item(key = "sources") {
            // 07：顺序 片名→简介卡→播放源→选集。
            PlayerSourceRow(item.groups, group, { target ->
                val urls = item.groups.getOrNull(target)?.episodes?.map { it.url }.orEmpty()
                dev.yingzhou.app.player.PlaybackChainRules.nearestPlayable(urls, episode)
                    ?.let { onSelect(target, it) }
            })
        }
        item(key = "episodes") {
            // 选集新布局：分段横滑（每段 30 集）+ 本段紧凑 chip 横滑，
            // 单集也只是小 chip，不再是大按钮（用户反馈旧版没变样）。
            var segment by remember(group, episodes.size) {
                mutableIntStateOf(EpisodeLayoutRules.segmentOf(episode))
            }
            LaunchedEffect(group, episode) {
                segment = EpisodeLayoutRules.segmentOf(episode)
            }
            val range = EpisodeLayoutRules.segmentRange(episodes.size, segment)
            Row(Modifier.fillMaxWidth().padding(start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("选集", fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("共 ${episodes.size} 集" + episodes.getOrNull(episode)?.let { " · 正在播放 ${it.name}" }.orEmpty(),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onAllEpisodes, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 7.dp, bottomEnd = 18.dp, bottomStart = 7.dp)) { Text("全部选集", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
            }
            EpisodeSegmentRow(episodes.size, segment) { segment = it }
            if (episodes.isEmpty()) Box(Modifier.padding(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 8.dp)) {
                dev.yingzhou.app.ui.InlineEmptyState("该线路暂无选集", "换一条线路，或在全部选集里看看其他来源。",
                    icon = dev.yingzhou.app.ui.appGlyph("list"))
            } else {
                val chipRow = rememberLazyListState()
                LaunchedEffect(group, segment, episode) {
                    val within = episode - range.first
                    if (within in 0 until (range.last - range.first + 1)) {
                        chipRow.scrollToItem(within)
                    }
                }
                LazyRow(state = chipRow, contentPadding = PaddingValues(horizontal = dev.yingzhou.app.ui.YzSpace.page, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(
                        episodes.subList(range.first, range.last + 1),
                        key = { offset, _ -> range.first + offset },
                    ) { offset, value ->
                        val index = range.first + offset
                        EpisodeChip(
                            name = value.name.ifBlank { "第 ${index + 1} 集" },
                            index = index,
                            selected = index == episode,
                            onClick = { onSelect(group, index) },
                            enabled = value.url.isNotBlank(),
                        )
                    }
                }
            }
        }
        // 优化09：详情区块与详情页弹层同一套组件（简介/演职/剧照/预告/
        // 短评/相关），滚动即可见；ⓘ 弹层保留全部资料入口不重复造。
        // 相关推荐点按走播放页内搜索页签（onSearchTitle），不另起页面。
        item(key = "detail-sections") {
            if (showExternal) {
                TitleDetailSections(detail, onSearchTitle = onSearchTitle, onPerson = onPerson)
            } else {
                DetailOverviewSection(detail.overview)
                Spacer(Modifier.height(24.dp))
            }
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

/** 全屏详情（与信息区同一套豆瓣样式分区，资料更完整地纵向展开）。 */
@Composable
internal fun PlayerDescription(vod: Vod, detail: EnrichedTitleDetail, onClose: () -> Unit,
    onPerson: ((dev.yingzhou.app.recommendation.CastMember) -> Unit)? = null,
    modifier: Modifier = Modifier) {
    Box(modifier) {
        // 07：弹层空白用海报模糊背景填，内容上提贴合。
        // 优化17：模糊底只解码 160px 小图，不按弹层全尺寸解码再模糊。
        val bg = detail.backdrop.ifBlank { detail.poster.ifBlank { vod.vodPic } }
        val bgContext = LocalContext.current
        val bgModel = remember(bgContext, bg) {
            if (bg.isBlank()) null else dev.yingzhou.app.ui.imaging.CoverUrl.request(
                bgContext, bg, targetPx = 160)
        }
        if (bgModel != null) AsyncImage(bgModel, null, contentScale = ContentScale.Crop,
            alpha = .32f,
            modifier = Modifier.fillMaxSize().blur(28.dp))
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = dev.yingzhou.app.ui.YzSpace.page, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("详情", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            IconButton(onClick = onClose) { Icon(dev.yingzhou.app.ui.appGlyph("close"), "关闭详情") }
        }
        Spacer(Modifier.height(2.dp))
        LazyColumn(Modifier.weight(1f)) {
            item(key = "header") { TitleDetailHeader(vod, detail, compact = true) }
            item(key = "sections") { TitleDetailSections(detail, onPerson = onPerson) }
        }
    }
    }
}
