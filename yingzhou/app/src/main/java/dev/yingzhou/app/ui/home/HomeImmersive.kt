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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.yingzhou.app.ui.medialist.BadgeRow
import dev.yingzhou.app.ui.medialist.CardArtworkImage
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

    /** 大图徽章行全显：评分/规格/产地/评级/集数全真实字段，设置开关真生效。 */
    fun badges(vod: Vod): List<String> =
        MediaBadges.forVod(vod).map { it.label }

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

    /**
     * 分类拼贴取图（学参考首页全部分类拼贴卡）：同分类货架/列表里
     * 最多 4 张不同海报拼一卡；不足 4 张就少拼，不拿无关图充数，
     * 一张都没有回空列表走渐变+分类名。
     */
    fun categoryArts(
        classes: List<VodClass>,
        sections: List<HomeSection>,
        content: List<Vod>,
        limit: Int = 4,
    ): Map<String, List<String>> = classes.associate { category ->
        val section = sections.firstOrNull {
            it.typeId.isNotBlank() && it.typeId == category.typeId
        } ?: sections.firstOrNull { it.title == category.typeName }
        val pool = (section?.items.orEmpty() +
            content.filter { it.typeName == category.typeName })
        val arts = pool.map { it.vodPic.ifBlank { it.vodBackdrop } }
            .filter { it.isNotBlank() }.distinct().take(limit.coerceAtLeast(1))
        category.typeId to arts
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
    onCurrentArt: (String) -> Unit = {},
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
    val intervalSec = CarouselWindow.autoIntervalSec(
        spec.detail.has("heroIntervalSec"), spec.detail.n("heroIntervalSec"))
    if (interactive && intervalSec != null &&
        YzMotion.carouselAutoPlayAllowed(count, reducedMotion) && !dragged) {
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
    val activeArt = posters[active].let { it.vodBackdrop.ifBlank { it.vodPic } }
    LaunchedEffect(activeArt) { onCurrentArt(activeArt) }
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxWidth().height(heightDp.dp)
        .semantics { contentDescription = "沉浸推荐大图，共${count}部影片" }) {
        // 背景氛围色随轮播页交叉过渡（深蓝→深红平滑溶接，不硬切）。
        CarouselBackdropCrossfade(
            pager, posters.map { it.vodBackdrop.ifBlank { it.vodPic } })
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
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        // 视差：图比页慢半拍，滑动有纵深；只在图层读偏移。
                        val o = (page - pager.currentPage - pager.currentPageOffsetFraction)
                            .coerceIn(-1f, 1f)
                        scaleX = 1.12f; scaleY = 1.12f
                        translationX = o * size.width * .08f
                    },
                    contentScale = ContentScale.Crop,
                )
                // 预览同款渐隐：顶部轻压暗托站源胶囊，下部渐隐入页面
                // 底色，标题区落在渐隐带上，深浅主题都可读。
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to c.background.copy(alpha = .48f),
                    .26f to Color.Transparent,
                    .46f to Color.Transparent,
                    .72f to c.background.copy(alpha = .55f),
                    .99f to c.background,
                )))
                // 侧边暗角叠纵向溶底成多层渐变（电影氛围，同首页
                // cinema 形态与详情背景同一强度）。
                Box(Modifier.fillMaxSize().background(
                    dev.yingzhou.app.ui.cinemaVignetteBrush()))
                // 信息层文字影（同 Cinema）：溶底上半稀，标题压海报时
                // 影色取页面底色托字，浅色深字白影、深色白字黑影。
                val heroTextShadow = Shadow(c.background, Offset(0f, 1f), 6f)
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Text(
                        displayName,
                        fontSize = HomeRules.heroTitleSp(displayName, spec.fontScale).sp,
                        lineHeight = (HomeRules.heroTitleSp(displayName, spec.fontScale) * 1.18f).sp,
                        fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp,
                        color = c.onBackground,
                        style = MaterialTheme.typography.titleLarge
                            .copy(shadow = heroTextShadow),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    val status = HomeRules.heroStatusLine(vod)
                    if (status.isNotBlank()) Text(
                        status,
                        fontSize = (HomeRules.HERO_STATUS_SP * spec.fontScale).sp, fontWeight = FontWeight.Medium,
                        style = MaterialTheme.typography.bodySmall
                            .copy(shadow = heroTextShadow),
                        color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    // 徽章全显：分级/评分/规格/产地/集数真实全显，
                    // 共享 BadgeRow 消费样式/大小/排列设置，无识别不占位。
                    val badges = ImmersiveHomeRules.badges(vod)
                    if (badges.isNotEmpty()) BadgeRow(badges)
                    val overview = HomeRules.heroSynopsis(vod)
                    if (overview.isNotBlank()) Text(
                        overview, fontSize = (HomeRules.HERO_SYNOPSIS_SP * spec.fontScale).sp, lineHeight = (HomeRules.HERO_SYNOPSIS_LINE_SP * spec.fontScale).sp,
                        style = MaterialTheme.typography.bodySmall
                            .copy(shadow = heroTextShadow),
                        color = c.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth(),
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
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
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
            val cardWidth = (maxWidth * .54f).coerceAtMost(240.dp)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(entries.take(12), key = { it.sourceId + "|" + it.vodId + "|" + it.updatedAt }) { entry ->
                    val displayName = entry.vodName.ifBlank { "未知片名" }
                    Column(
                        Modifier.width(cardWidth)
                            .semantics { contentDescription = "继续观看：$displayName" }
                            .clickable(role = Role.Button) { onOpen(entry) },
                    ) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surfaceVariant),
                        ) {
                            if (entry.vodPic.isBlank()) {
                                PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
                            } else {
                                val context = LocalContext.current
                                // 全图完整显示：竖海报不被 16:9 横卡裁掉主体/片名。
                                CardArtworkImage(
                                    model = remember(context, entry.vodPic) {
                                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                                            context, entry.vodPic,
                                        ).newBuilder().size(640, 360).build()
                                    },
                                    contentDescription = displayName,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        // 类型/集名/百分比/进度条全在图外下方，不压图、不遮标题。
                        val percent = ImmersiveHomeRules.historyPercent(entry)
                        val caption = listOf(entry.typeName, entry.episodeName,
                            percent?.let { "$it%" }.orEmpty())
                            .filter { it.isNotBlank() }.distinct().joinToString("  ·  ")
                        if (caption.isNotBlank()) Text(
                            caption, fontSize = 11.sp, color = c.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        if (percent != null) Box(
                            Modifier.fillMaxWidth().padding(top = 5.dp)
                                .height(3.dp).clip(RoundedCornerShape(2.dp))
                                .background(c.onSurface.copy(alpha = .18f)),
                        ) {
                            Box(
                                Modifier.fillMaxHeight()
                                    .fillMaxWidth(percent / 100f)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(c.primary),
                            )
                        }
                        Text(
                            displayName, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold, color = c.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 5.dp),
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
    artsByTypeId: Map<String, List<String>>,
    countByTypeId: Map<String, Int>,
    onPick: (VodClass) -> Unit,
) {
    if (classes.isEmpty()) return
    val c = MaterialTheme.colorScheme
    Column {
        ImmersiveSectionHeader("全部分类", "点分类筛下方")
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            classes.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    row.forEach { category ->
                        val arts = artsByTypeId[category.typeId].orEmpty()
                        // 分类拼贴卡重做：上方拼贴图区（每张海报 Fit 完整
                        // 显示、空边模糊氛围底），下方独立文字条放部数+
                        // 分类名，不再压图、不铺底部渐变遮海报片名。
                        Column(
                            Modifier.weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(c.surfaceContainerHigh.copy(alpha = .72f))
                                .border(1.dp, c.outlineVariant.copy(alpha = .5f),
                                    RoundedCornerShape(12.dp))
                                .semantics {
                                    contentDescription = "分类：${category.typeName}"
                                }
                                .clickable(role = Role.Button) { onPick(category) },
                        ) {
                            Box(
                                Modifier.fillMaxWidth().height(44.dp)
                                    .background(Brush.linearGradient(
                                        listOf(c.primaryContainer, c.surfaceVariant))),
                            ) {
                                if (arts.isNotEmpty()) {
                                    val context = LocalContext.current
                                    Row(Modifier.fillMaxSize()) {
                                        arts.forEach { tileArt ->
                                            CardArtworkImage(
                                                model = remember(context, tileArt) {
                                                    dev.yingzhou.app.ui.imaging.CoverUrl.request(
                                                        context, tileArt,
                                                    ).newBuilder().size(160, 240).build()
                                                },
                                                contentDescription = null,
                                                modifier = Modifier.weight(1f)
                                                    .fillMaxHeight(),
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    category.typeName.ifBlank { "分类" },
                                    fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                    color = c.onSurface, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                val count = countByTypeId[category.typeId]
                                if (count != null && count > 0) Text(
                                    "$count 部", fontSize = 10.sp,
                                    color = c.onSurfaceVariant, maxLines = 1,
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
