package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.yingzhou.app.data.ContinueWatchingRules
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 沉浸大图首页组件（重置施工路C，照主界面预览-20261224）：
 * 全屏背景大图（标题/徽章/简介/指示点压图下沿居中）→ 历史观看
 * 横滑 → 全部分类三列图块 → 下方三列卡片（网格本体在
 * RefinedHomeScreen）。只在主题 homeForm=immersive 时渲染；
 * classic 骨架与「删首页继续观看」口径不受影响，历史区是该
 * 形态的定义组成，主题可用 homeShowHistory 关掉。
 * 全部文案只用真实字段：无评分不编分、无进度不画假进度条。
 */

/** 沉浸首页纯规则（可单测）：徽章、历史文案、分类图块取图。 */
object ImmersiveHomeRules {

    /** 大图徽章行：评分★ / 豆瓣 / 画质规格 / 集数，最多 4 个，全真实字段。 */
    fun badges(vod: Vod): List<String> {
        val out = mutableListOf<String>()
        HomeRules.heroScore(vod)?.let { out += "★ ${HomeRules.formatScore(it)}" }
        HomeRules.doubanBadge(vod)?.let { out += it }
        out += MediaBadges.of(vod.vodName, vod.vodRemarks, vod.vodPlayFrom, limit = 2)
            .filter { it !in setOf("完结", "更新中") }
        HomeRules.episodeLabel(vod).takeIf { it.isNotBlank() }?.let { out += it }
        return out.distinct().take(4)
    }

    /** 历史卡副文：剩余时长优先，其次集名/备注/类型；都没有回空串隐藏。 */
    fun historyMeta(entry: LibraryStore.HistoryEntry): String =
        ContinueWatchingRules.remainingLabel(entry.positionMs, entry.durationMs)
            ?: entry.episodeName.ifBlank { entry.vodRemarks }
                .ifBlank { entry.typeName }.trim()

    /** 历史进度百分比：时长未知回 null（不画假进度）。 */
    fun historyPercent(entry: LibraryStore.HistoryEntry): Int? =
        if (entry.durationMs > 0L && entry.positionMs > 0L)
            (ContinueWatchingRules.fraction(entry.positionMs, entry.durationMs) * 100)
                .toInt().coerceIn(0, 100)
        else null

    /**
     * 分类图块取图：优先同 typeId 货架首图，其次同名货架，再次
     * 首页列表里同 typeName 的首图；都没有回空串，图块走纯色渐变
     * +分类名，不拿无关图充数。
     */
    fun categoryArt(
        classes: List<VodClass>,
        sections: List<HomeSection>,
        content: List<Vod>,
    ): Map<String, String> = classes.associate { category ->
        val fromSection = sections.firstOrNull {
            it.typeId.isNotBlank() && it.typeId == category.typeId
        } ?: sections.firstOrNull { it.title == category.typeName }
        val art = fromSection?.items?.firstOrNull {
            it.vodBackdrop.isNotBlank() || it.vodPic.isNotBlank()
        }?.let { it.vodBackdrop.ifBlank { it.vodPic } }
            ?: content.firstOrNull {
                it.typeName == category.typeName &&
                    (it.vodBackdrop.isNotBlank() || it.vodPic.isNotBlank())
            }?.let { it.vodBackdrop.ifBlank { it.vodPic } }
            ?: ""
        category.typeId to art
    }
}

/**
 * 沉浸大图：整宽高图轮播，背景图全屏铺满并在下沿渐隐入页面底色，
 * 标题居中大字、元信息小字、徽章行、简介两行、指示点依次压底。
 * [heightDp] 由调用方按屏高 63% 钳制（HomeFormRules）。
 * 点图进详情/播放（与首页其他卡同一 openItem 口径）。
 */
@Composable
fun ImmersiveHomeHero(
    items: List<Vod>,
    spec: HomeLayoutSpec,
    onOpen: (Vod) -> Unit,
    heightDp: Int,
    interactive: Boolean = true,
) {
    val posters = remember(items) { HomeRules.heroItems(items) }
    if (posters.isEmpty()) return
    val c = MaterialTheme.colorScheme
    val count = posters.size
    val pager = rememberPagerState(
        initialPage = CarouselWindow.initial(count),
    ) { CarouselWindow.pages(count) }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val reducedMotion = rememberYzReducedMotion()
    val life = LocalLifecycleOwner.current.lifecycle
    val intervalSec = spec.detail.n("heroIntervalSec").let {
        if (it > 0f) it.toLong() else 6L
    }
    if (interactive && YzMotion.carouselAutoPlayAllowed(count, reducedMotion) && !dragged) {
        LaunchedEffect(pager, life, intervalSec) {
            life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    snapshotFlow { pager.isScrollInProgress }.first { !it }
                    delay(intervalSec * 1000)
                    if (pager.isScrollInProgress) continue
                    if (pager.currentPage == pager.pageCount - 1) {
                        pager.scrollToPage(CarouselWindow.initial(count) - 1)
                    }
                    pager.animateScrollToPage(pager.currentPage + 1)
                }
            }
        }
    }
    val active = CarouselWindow.index(pager.currentPage, count)
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().height(heightDp.dp)
        .semantics { contentDescription = "沉浸推荐大图，共${count}部影片" }) {
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val vod = posters[CarouselWindow.index(page, count)]
            val displayName = vod.vodName.ifBlank { "未知片名" }
            val art = vod.vodBackdrop.ifBlank { vod.vodPic }
            val context = LocalContext.current
            var artAttempt by remember(art) { mutableIntStateOf(0) }
            Box(
                Modifier.fillMaxSize().background(c.surfaceVariant)
                    .clickable(role = Role.Button) { onOpen(vod) }
                    .semantics { contentDescription = "查看影片：$displayName" },
            ) {
                if (art.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
                else AsyncImage(
                    model = remember(context, art, vod.vodPicHeaders, artAttempt) {
                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                            context, art, vod.vodPicHeaders, attempt = artAttempt,
                            crossfade = true,
                            onError = { if (artAttempt == 0) artAttempt = 1 },
                        ).newBuilder().size(1080, 1350).build()
                    },
                    contentDescription = displayName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
                // 预览同款渐隐：顶部轻压暗托站源胶囊，下部渐隐入页面
                // 底色，标题区落在渐隐带上，深浅主题都可读。
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .42f),
                    .26f to Color.Transparent,
                    .46f to Color.Transparent,
                    .72f to c.background.copy(alpha = .55f),
                    .99f to c.background,
                )))
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        displayName,
                        fontSize = (34f * spec.fontScale).sp,
                        lineHeight = (39f * spec.fontScale).sp,
                        fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp,
                        color = c.onBackground, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    val meta = HomeRules.heroMeta(vod)
                    if (meta.isNotEmpty()) Text(
                        meta.joinToString("  ·  "),
                        fontSize = 11.sp, letterSpacing = 1.5.sp,
                        color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    val badges = ImmersiveHomeRules.badges(vod)
                    if (badges.isNotEmpty()) Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        badges.forEach { badge ->
                            Text(
                                badge, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                                color = c.onSurface, maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(7.dp))
                                    .background(c.surface.copy(alpha = .55f))
                                    .border(1.dp, c.outlineVariant.copy(alpha = .6f),
                                        RoundedCornerShape(7.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    val overview = HomeRules.overview(vod)
                    if (overview.isNotBlank()) Text(
                        overview, fontSize = 13.sp, lineHeight = 21.sp,
                        color = c.onSurfaceVariant, textAlign = TextAlign.Center,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 330.dp),
                    )
                    // 指示点占位恒定高：单张时不显点也不跳版。
                    Box(Modifier.height(32.dp), contentAlignment = Alignment.Center) {
                        if (count > 1) Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(count) { i ->
                                val dotWidth by animateDpAsState(
                                    targetValue = if (i == active) 20.dp else 6.dp,
                                    animationSpec = YzMotion.selection(reducedMotion),
                                    label = "immersiveDot",
                                )
                                Box(
                                    Modifier.size(width = 28.dp, height = 32.dp)
                                        .semantics {
                                            contentDescription = "第${i + 1}张，共${count}张"
                                            selected = i == active
                                        }
                                        .clickable(role = Role.Button) {
                                            scope.launch {
                                                pager.animateScrollToPage(
                                                    CarouselWindow.initial(count) + i)
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier.size(width = dotWidth, height = 6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(
                                                if (i == active) c.primary
                                                else c.onSurface.copy(alpha = .35f)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 沉浸首页区块头：标题 + 副标 + 右侧行动（历史「全部 ›」）。 */
@Composable
fun ImmersiveSectionHeader(
    title: String,
    subtitle: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
        if (subtitle.isNotBlank()) Text(
            subtitle, fontSize = 11.sp, color = c.onSurfaceVariant,
            modifier = Modifier.padding(start = 7.dp),
        )
        Spacer(Modifier.weight(1f))
        if (actionLabel.isNotBlank() && onAction != null) {
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(actionLabel, fontSize = 12.sp, color = c.primary)
            }
        }
    }
}

/**
 * 历史观看横滑（沉浸形态专属）：16:9 缩略图卡，类型徽章、集名、
 * 进度条与百分比、标题、剩余时长，全真实历史字段；无历史整区
 * 不渲染（调用方判空）。点卡由调用方转 Vod 进详情续播链路。
 */
@Composable
fun HomeHistoryRail(
    entries: List<LibraryStore.HistoryEntry>,
    onOpen: (LibraryStore.HistoryEntry) -> Unit,
    onOpenAll: () -> Unit,
) {
    if (entries.isEmpty()) return
    val c = MaterialTheme.colorScheme
    Column {
        ImmersiveSectionHeader("历史观看", "接着看", "全部 ›", onOpenAll)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = (maxWidth * .62f).coerceAtMost(320.dp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                items(entries.take(12), key = { it.sourceId + "|" + it.vodId + "|" + it.updatedAt }) { entry ->
                    val displayName = entry.vodName.ifBlank { "未知片名" }
                    Column(
                        Modifier.width(cardWidth)
                            .semantics { contentDescription = "继续观看：$displayName" }
                            .clickable(role = Role.Button) { onOpen(entry) },
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(c.surfaceVariant),
                        ) {
                            if (entry.vodPic.isBlank()) {
                                PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
                            } else {
                                val context = LocalContext.current
                                AsyncImage(
                                    model = remember(context, entry.vodPic) {
                                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                                            context, entry.vodPic,
                                        ).newBuilder().size(640, 360).build()
                                    },
                                    contentDescription = displayName,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = .28f),
                                .38f to Color.Transparent,
                                .62f to Color.Transparent,
                                1f to Color.Black.copy(alpha = .5f),
                            )))
                            if (entry.typeName.isNotBlank()) Text(
                                entry.typeName, fontSize = 11.sp, color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.TopStart)
                                    .padding(8.dp).clip(RoundedCornerShape(7.dp))
                                    .background(Color.Black.copy(alpha = .45f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                            if (entry.episodeName.isNotBlank()) Text(
                                entry.episodeName, fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold, color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.align(Alignment.TopEnd)
                                    .padding(top = 9.dp, end = 10.dp)
                                    .widthIn(max = 140.dp),
                            )
                            val percent = ImmersiveHomeRules.historyPercent(entry)
                            if (percent != null) {
                                Text(
                                    "$percent%", fontSize = 12.sp, color = Color.White,
                                    modifier = Modifier.align(Alignment.BottomEnd)
                                        .padding(end = 10.dp, bottom = 13.dp),
                                )
                                Box(
                                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                        .height(3.dp).clip(RoundedCornerShape(2.dp))
                                        .background(Color.White.copy(alpha = .35f)),
                                ) {
                                    Box(
                                        Modifier.fillMaxHeight()
                                            .fillMaxWidth(percent / 100f)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(c.primary),
                                    )
                                }
                            }
                        }
                        Text(
                            displayName, fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold, color = c.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 7.dp),
                        )
                        val meta = ImmersiveHomeRules.historyMeta(entry)
                        if (meta.isNotBlank()) Text(
                            meta, fontSize = 11.sp, color = c.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 全部分类三列图块：真实分类全量铺开（不横滑藏分类），图块底图
 * 取同分类货架/列表首图，无图走主题渐变；点块进该分类，下方
 * 网格即该分类片目（与分类轨同一 openCategory 口径）。
 */
@Composable
fun HomeCategoryTiles(
    classes: List<VodClass>,
    artByTypeId: Map<String, String>,
    countByTypeId: Map<String, Int>,
    onPick: (VodClass) -> Unit,
) {
    if (classes.isEmpty()) return
    val c = MaterialTheme.colorScheme
    Column {
        ImmersiveSectionHeader("全部分类", "点分类筛下方")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            classes.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { category ->
                        val art = artByTypeId[category.typeId].orEmpty()
                        Box(
                            Modifier.weight(1f).height(74.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Brush.linearGradient(
                                    listOf(c.primaryContainer, c.surfaceVariant)))
                                .border(1.dp, c.outlineVariant.copy(alpha = .5f),
                                    RoundedCornerShape(16.dp))
                                .semantics {
                                    contentDescription = "分类：${category.typeName}"
                                }
                                .clickable(role = Role.Button) { onPick(category) },
                        ) {
                            if (art.isNotBlank()) {
                                val context = LocalContext.current
                                AsyncImage(
                                    model = remember(context, art) {
                                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                                            context, art,
                                        ).newBuilder().size(420, 240).build()
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                                Box(Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0f to Color.Black.copy(alpha = .18f),
                                        1f to Color.Black.copy(alpha = .72f),
                                    )))
                            }
                            Column(
                                Modifier.align(Alignment.BottomStart)
                                    .padding(start = 11.dp, bottom = 9.dp),
                            ) {
                                val count = countByTypeId[category.typeId]
                                if (count != null && count > 0) Text(
                                    "$count 部", fontSize = 10.sp,
                                    color = if (art.isNotBlank()) Color.White.copy(alpha = .85f)
                                        else c.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Text(
                                    category.typeName.ifBlank { "分类" },
                                    fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                    color = if (art.isNotBlank()) Color.White else c.onSurface,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    // 末行不足三块时补空位保三列对齐，不拉伸图块。
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
