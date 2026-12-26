package dev.yingzhou.app.ui.home

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.medialist.BadgeRow
import dev.yingzhou.app.ui.rememberYzReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs

internal fun HomeDetail.tint(key: String, fallback: Color) = s(key).let {
    if (it == "auto") fallback else Color((0xff000000L or it.drop(1).toLong(16)).toInt())
}
internal fun HomeDetail.align(key: String) = when (s(key)) {
    "end" -> TextAlign.End
    "center" -> TextAlign.Center
    else -> TextAlign.Start
}

@Composable
internal fun StudioHero(items: List<Vod>, spec: HomeLayoutSpec, onOpen: (Vod) -> Unit,
    onCurrentArt: (String) -> Unit = {}) {
    val d = spec.detail
    val mode = spec.heroStyle
    val count = items.size
    if (count == 0 || mode == "none") return

    val firstItem = items.first()
    val pager = key(count, firstItem.vodId, firstItem.vodName) {
        rememberPagerState(initialPage = CarouselWindow.initial(count)) {
            CarouselWindow.pages(count)
        }
    }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val activeArt = items[CarouselWindow.index(pager.currentPage, count)]
        .let { it.vodBackdrop.ifBlank { it.vodPic } }
    LaunchedEffect(activeArt) { onCurrentArt(activeArt) }
    val currentInteraction = remember(pager) { MutableInteractionSource() }
    val pressed by currentInteraction.collectIsPressedAsState()
    val focused by currentInteraction.collectIsFocusedAsState()
    val life = LocalLifecycleOwner.current.lifecycle
    // 没配间隔默认 6 秒自动滑；主题显式 0（手动）才停，见 CarouselWindow。
    val interval = CarouselWindow.autoIntervalSec(d.has("heroIntervalSec"), d.n("heroIntervalSec"))
    val accessibility = LocalAccessibilityManager.current
    val configuredDelay = ((interval ?: 6L) * 1000).coerceAtLeast(1000L)
    val cycleDelay = accessibility?.calculateRecommendedTimeoutMillis(
        originalTimeoutMillis = configuredDelay,
        containsIcons = false,
        containsText = true,
        containsControls = true,
    )?.coerceAtLeast(configuredDelay) ?: configuredDelay

    val reducedMotion = rememberYzReducedMotion()
    // 系统减少动画时停自动轮播（即使主题配了间隔），手滑不受影响。
    if (YzMotion.carouselAutoPlayAllowed(count, reducedMotion) && interval != null && !dragged && !pressed && !focused) {
        LaunchedEffect(pager, life, interval, count, cycleDelay) {
            life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    snapshotFlow { pager.isScrollInProgress }.first { !it }
                    delay(cycleDelay)
                    if (pager.isScrollInProgress) continue
                    val pageCount = pager.pageCount
                    if (pageCount < 2) break
                    if (pager.currentPage >= pageCount - 1) {
                        val origin = CarouselWindow.initial(count)
                        if (origin in 1 until pageCount) {
                            pager.scrollToPage(origin - 1)
                        } else {
                            pager.scrollToPage(0)
                            continue
                        }
                    }
                    val nextPage = pager.currentPage + 1
                    if (nextPage in 0 until pager.pageCount) {
                        pager.animateScrollToPage(nextPage)
                    }
                }
            }
        }
    }
    val active by remember(pager, count) {
        derivedStateOf {
            CarouselWindow.index(pager.currentPage, count).coerceIn(0, count - 1)
        }
    }
    val elevated = d.n("heroShadowDp").dp
    // 夜航船头形：主题 hero 半径派生对角一大一小。
    val curve = remember(d, spec.radiusDp) {
        nightSailShape(d.n("heroRadiusDp",spec.radiusDp.toFloat()).dp)
    }
    val layered = mode == "portrait" || mode == "stacked" || mode == "deck"
    val ink = d.tint("heroInk", Color.White)
    // 背景沉浸只跟轮播图（哥哥纠正）：压暗中性黑/白托标题，
    // 氛围色由当前片取色溶接，主题只影响功能按键等控件色。
    val shade = if (ink.luminance() > .23f) Color.Black else Color.White
    val dim = d.n("heroDim")
    val titleSize = maxOf(dev.yingzhou.app.ui.medialist.PageDesignRules.heroTitleSp(d.n("heroTitleSp") * spec.fontScale), HomeRules.heroTitleSp("", spec.fontScale, compact = mode == "portrait" || mode == "split"))
    val metaSize = maxOf(d.n("heroMetaSp"), HomeRules.HERO_STATUS_SP) * spec.fontScale
    val synopsisSize = HomeRules.HERO_SYNOPSIS_SP * spec.fontScale
    val textPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp, top = 12.dp)
    val minimumTextHeight = with(LocalDensity.current) {
        (titleSize * 1.18f * 2f + metaSize * 1.28f + synopsisSize * 1.5f * 2f).sp.toDp() + 36.dp + 28.dp
    }
    val gradient = remember(mode, shade, dim) {
        Brush.verticalGradient(
            0f to Color.Transparent,
            (if (mode == "immersive") .15f else .34f) to Color.Transparent,
            .62f to shade.copy(alpha = dim * .48f),
            .82f to shade.copy(alpha = dim * .82f),
            1f to shade.copy(alpha = (dim * 1.08f).coerceAtMost(1f)),
        )
    }

    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = elevated / 2)) {
            if (maxWidth < 1.dp) return@BoxWithConstraints
            val height = maxOf(
                spec.heroHeightDp.coerceIn(140, 460).dp,
                minimumTextHeight,
            )
            val width = when {
                d.has("heroWidth") -> maxWidth * d.n("heroWidth")
                mode == "portrait" -> minOf(height * (2f / 3f), maxWidth * .65f)
                mode == "deck" -> maxWidth * .64f
                mode == "stacked" || mode == "flat" -> maxWidth * .82f
                else -> maxWidth
            }.coerceIn(minOf(48.dp, maxWidth), maxWidth)
            val gutter = if (mode == "flat") 0.dp else ((maxWidth-width)/2).coerceAtLeast(0.dp)
            val gap = d.n("heroGapDp", if (layered) -24f else 8f).dp
                .coerceAtLeast(minOf(width, 24.dp) - width)
            if (layered || mode == "immersive") Box(Modifier.fillMaxWidth().height(height).clip(curve)) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                // 模糊底随滑动交叉淡化溶接（同 HomePosterCarousel）。
                CarouselBackdropCrossfade(pager, items.map { it.vodPic })
                Box(Modifier.fillMaxSize().background(shade.copy(.28f)))
            }
            HorizontalPager(pager, Modifier.fillMaxWidth().height(height),
                contentPadding = PaddingValues(horizontal = gutter), pageSize = PageSize.Fixed(width),
                pageSpacing = gap, beyondViewportPageCount = if (layered) 2 else 1) { page ->
                val index = CarouselWindow.index(page, count).coerceIn(0, count - 1)
                val vod = items[index]
                val copy = rememberStudioCopy(vod)
                val offscreenInteraction = remember(page) { MutableInteractionSource() }
                val interaction = if (page == pager.currentPage) {
                    currentInteraction
                } else {
                    offscreenInteraction
                }
                val pagePressed by interaction.collectIsPressedAsState()

                // 偏移只在放置/图层阶段读，拖动时不逐帧重组页内容。
                Box(Modifier.fillMaxSize().carouselPageZIndex(pager, page).graphicsLayer {
                    val offset = (page - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-1f,1f)
                    val dist = abs(offset)
                    val deck = mode == "deck"
                    scaleX = if (layered) 1f - .11f * dist else 1f
                    scaleY = if (layered) 1f - .17f * dist else 1f
                    if (pagePressed) {
                        scaleX *= .985f
                        scaleY *= .985f
                    }
                    if (deck) { rotationZ = 7f * offset; translationY = size.height * .03f * dist }
                    if (mode == "immersive") alpha = 1f - .25f * dist
                }.shadow(elevated, curve).clip(curve).background(MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (spec.borderWidthDp > 0f) Modifier.border(spec.borderWidthDp.dp, ink.copy(.24f), curve) else Modifier)
                    .semantics(mergeDescendants = true) {
                        if (count > 1) stateDescription = "第 ${index + 1} 张，共 $count 张"
                    }
                    .clickable(
                        interactionSource = interaction,
                        indication = LocalIndication.current,
                        role = Role.Button,
                        onClickLabel = "查看详情",
                    ) { onOpen(vod) }) {
                    val split = mode == "split" && width >= 212.dp
                    if (split) Box(Modifier.fillMaxSize().background(shade.copy(dim)))
                    val pic = Modifier.fillMaxHeight().fillMaxWidth(if (split) .42f else 1f)
                    StudioPoster(
                        model = vod.vodPic,
                        title = copy.title,
                        modifier = pic,
                    )
                    if (!split) Box(Modifier.fillMaxSize().background(gradient))
                    // 顶部压暗：海报延展感 + 指示/胶囊区与图面分层。
                    if (!split) Box(Modifier.align(Alignment.TopStart).fillMaxWidth().height(64.dp)
                        .background(Brush.verticalGradient(listOf(shade.copy(alpha = dim * .34f), Color.Transparent))))
                    if (!split) Column(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 16.dp),
                        horizontalAlignment = Alignment.End) {
                        Text(nightIndexText(index), fontSize = 20.sp, lineHeight = 22.sp,
                            fontWeight = FontWeight.ExtraBold, color = ink.copy(alpha = .5f), maxLines = 1)
                        NightWake(Modifier.width(36.dp).height(7.dp), color = ink)
                    }
                    val block = if (split) Alignment.CenterEnd else Alignment.BottomStart
                    Column(Modifier.align(block).fillMaxWidth(if (split) .58f else 1f).padding(textPadding),
                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        HeroText(copy.title,HomeRules.heroTitleSp(copy.title, spec.fontScale, compact = split || mode == "portrait"),ink,d,2)
                        // 文字/徽章显示升级：状态集数行 → 徽章全显行 →
                        // 简介两行，真实有才显（参考图感觉，不照抄布局）。
                        val status = HomeRules.heroStatusLine(vod)
                            .ifBlank { copy.heroMeta }
                        if (status.isNotBlank()) HeroText(status,metaSize,ink,d,1)
                        val badges = remember(vod) { HomeRules.heroBadges(vod) }
                        if (badges.isNotEmpty()) BadgeRow(badges)
                        if (height >= 210.dp) {
                            val synopsis = remember(vod.vodContent, vod.vodName) {
                                HomeRules.heroSynopsis(vod)
                            }
                            if (synopsis.isNotBlank()) {
                                HeroText(synopsis,synopsisSize,ink,d,2,
                                    weight = FontWeight.Normal)
                            }
                        }
                    }
                }
            }
        }
        val c = MaterialTheme.colorScheme
        if (count > 1 && d.s("indicator") != "none") Row(
            Modifier.fillMaxWidth()
                .heightIn(min = 22.dp)
                .clearAndSetSemantics { },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
            Text("${nightIndexText(active)} / ${count.toString().padStart(2, '0')}",
                fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                color = c.onSurface, modifier = Modifier.padding(end = 8.dp))
            when (d.s("indicator")) {
                "dots" -> StudioHeroDots(active, count)
                "bar" -> BoxWithConstraints(
                    Modifier.width(104.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(c.onSurface.copy(.18f)),
                ) {
                    val segment = (maxWidth / count)
                        .coerceAtLeast(4.dp)
                        .coerceAtMost(maxWidth)
                    val position = (maxWidth - segment) *
                        (active.toFloat() / (count - 1).toFloat())
                    Box(
                        Modifier.offset(x = position)
                            .width(segment)
                            .fillMaxHeight()
                            .background(c.primary, RoundedCornerShape(3.dp)),
                    )
                }
                else -> Text("${active+1} / $count",Modifier.background(c.surface.copy(.85f),RoundedCornerShape(10.dp)).padding(horizontal=8.dp),color=c.onSurface,style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun StudioHeroDots(active: Int, count: Int) {
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val capacity = ((maxWidth.value - 12f) / 9f).toInt().coerceIn(1, 9)
        val visible = minOf(capacity, count)
        val start = (active - visible / 2).coerceIn(0, count - visible)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(visible) { slot ->
                val index = start + slot
                val current = index == active
                val boundary = (slot == 0 && start > 0) ||
                    (slot == visible - 1 && start + visible < count)
                val dotWidth by animateDpAsState(
                    targetValue = when {
                        current -> 16.dp
                        boundary -> 4.dp
                        else -> 5.dp
                    },
                    // 优化23：指示点走选中规格（原手写 180ms 与全 App 脱节），
                    // 颜色同步交叉，关动画时直接落位。
                    animationSpec = YzMotion.selection(rememberYzReducedMotion()),
                )
                val color by androidx.compose.animation.animateColorAsState(
                    when {
                        current -> c.primary
                        boundary -> c.onSurface.copy(alpha = .20f)
                        else -> c.onSurface.copy(alpha = .32f)
                    },
                    YzMotion.selection(rememberYzReducedMotion()),
                    label = "heroDotInk",
                )
                Box(
                    Modifier.padding(2.dp)
                        .size(dotWidth, if (boundary && !current) 4.dp else 5.dp)
                        .background(color, dev.yingzhou.app.ui.YzShape.prowBadge),
                )
            }
        }
    }
}

@Composable
private fun HeroText(value: String, size: Float, ink: Color, d: HomeDetail, lines: Int,
    weight: FontWeight = if (lines == 2) FontWeight.Bold else FontWeight.Medium) {
    Text(value,Modifier.fillMaxWidth(),fontSize=size.sp,lineHeight=(size*1.28f).sp,
        fontWeight=weight,textAlign=d.align("heroAlign"),
        color=ink, maxLines=lines,overflow=TextOverflow.Ellipsis,
        style=MaterialTheme.typography.bodyMedium.copy(shadow=Shadow(if(ink.luminance()>.23f) Color.Black else Color.White,blurRadius=5f)))
}
