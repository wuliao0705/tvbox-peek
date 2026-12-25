package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.layout
import kotlin.math.abs
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import androidx.compose.ui.platform.LocalContext
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** Content comes from the current source; swiping never starts a video by itself. */
@Composable
fun HomePosterCarousel(items: List<Vod>, onOpen: (Vod) -> Unit, spec: HomeLayoutSpec = HomeLayoutSpec()) {
    if (items.isEmpty() || spec.heroStyle == "none") return
    val posters = items.take(10)
    if (spec.detail.active || spec.heroStyle in setOf("deck", "split", "immersive")) {
        key(spec.heroStyle, posters.map { it.vodId }) { StudioHero(posters, spec, onOpen) }
        return
    }
    key(spec.heroStyle, posters.map { it.vodId }) {
        val initial = remember(posters.size) { CarouselWindow.initial(posters.size) }
        val pager = rememberPagerState(initialPage = initial, pageCount = { CarouselWindow.pages(posters.size) })
        CarouselAutoPlayEffect(pager, posters.size)
        BoxWithConstraints(Modifier.fillMaxWidth().clip(nightSailShape(spec.radiusDp.dp))) {
            val portrait = spec.heroStyle == "portrait" || spec.heroStyle == "coverflow"
            val layered = portrait || spec.heroStyle == "stacked"
            val flat = spec.heroStyle == "flat"
            val cardWidth = when {
                portrait -> (spec.heroHeightDp.dp * (2f / 3f)).coerceAtMost(maxWidth * .54f)
                layered -> (maxWidth * .82f).coerceAtMost(500.dp)
                flat -> (maxWidth * .8f).coerceAtMost(400.dp)
                else -> maxWidth
            }
            // 竖版卡宽被 .54 屏宽封顶时高度须跟着收，否则 400dp 高×177dp 宽把竖海报两侧裁没。
            val height = if (portrait) minOf(spec.heroHeightDp.dp, cardWidth * 1.5f) else spec.heroHeightDp.dp
            val side = if (flat) 0.dp else ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)
            Box(Modifier.fillMaxWidth().height(height + 22.dp)) {
                CarouselBackdrop(pager, posters)
                HorizontalPager(state = pager, contentPadding = PaddingValues(start = side, end = side),
                    pageSize = PageSize.Fixed(cardWidth), pageSpacing = if (layered) (-26).dp else 10.dp,
                    beyondViewportPageCount = 1, // 优化17：两侧各预载 1 页足够露出邻卡；2 页时 5 张大图常驻解码
                     modifier = Modifier.fillMaxWidth().height(height)) { index ->
                    val vod = posters[CarouselWindow.index(index, posters.size)]
                    val displayName = vod.vodName.ifBlank { "未知片名" }
                    // 夜航船头形：主题半径派生对角，轮播卡与货架海报同形。
                    val shape = nightSailShape(spec.radiusDp.dp)
                    // 偏移只在放置/图层阶段读，拖动时不逐帧重组页内容。
                    Box(Modifier.fillMaxWidth().height(height).carouselPageZIndex(pager, index)
                        .graphicsLayer {
                            val distance = abs((pager.currentPage - index) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                            scaleX = if (layered) 1f - distance * .10f else 1f
                            scaleY = if (layered) 1f - distance * .18f else 1f
                            transformOrigin = TransformOrigin(.5f, 1f)
                        }.shadow(3.dp, shape).clip(shape)
                        .then(if (spec.borderWidthDp > 0f) Modifier.border(spec.borderWidthDp.dp, Color.White.copy(alpha = .4f), shape) else Modifier)
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .semantics { contentDescription = "查看影片：$displayName" }
                        .clickable(role = Role.Button) { onOpen(vod) }) {
                        if (vod.vodPic.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
                        else AsyncImage(model = vod.vodPic, contentDescription = displayName,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        // 电影式渐变：顶压暗保氛围、底多段加深托标题。
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .22f), .30f to Color.Transparent,
                            .58f to Color.Transparent, .82f to Color(0xFF080E10).copy(alpha = .52f),
                            1f to Color(0xFF080E10).copy(alpha = .86f))))
                        // 编号索引压左上，与 Cinema Hero 同口径。
                        Column(Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 16.dp)) {
                            Text(nightIndexText(CarouselWindow.index(index, posters.size)),
                                fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold,
                                color = Color.White.copy(alpha = .55f), maxLines = 1)
                            NightWake(Modifier.width(36.dp).height(7.dp), color = Color.White)
                        }
                        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(displayName, style = MaterialTheme.typography.titleSmall.copy(fontSize = dev.yingzhou.app.ui.medialist.PageDesignRules.heroTitleSp(22f * spec.fontScale).sp, lineHeight = (26f * spec.fontScale).sp),
                                fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (vod.vodRemarks.isNotBlank()) Text(vod.vodRemarks, color = Color.White.copy(alpha = .88f),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * spec.fontScale).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                CarouselIndicator(pager, posters.size, Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

/** 生命周期、手势和当前滚动状态共同控制自动轮播，离开前台时暂停；
 * 系统减少动画（移除动画）时不自动推进，只留手滑。 */
@Composable
private fun CarouselAutoPlayEffect(pager: PagerState, count: Int) {
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val reducedMotion = rememberYzReducedMotion()
    val life = LocalLifecycleOwner.current.lifecycle
    if (YzMotion.carouselAutoPlayAllowed(count, reducedMotion) && !dragged) LaunchedEffect(pager, life, count) {
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                delay(6000)
                if (pager.isScrollInProgress) continue
                if (pager.currentPage == pager.pageCount - 1) {
                    pager.scrollToPage(CarouselWindow.initial(count) - 1)
                }
                pager.animateScrollToPage(pager.currentPage + 1)
            }
        }
    }
}

/** 叠层轮播页序：在放置阶段按距当前页的距离定 zIndex，避免组合阶段读滚动偏移逐帧重组。 */
internal fun Modifier.carouselPageZIndex(
    pager: androidx.compose.foundation.pager.PagerState,
    page: Int,
): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) {
        val distance = abs(page - pager.currentPage - pager.currentPageOffsetFraction)
            .coerceIn(0f, 1f)
        placeable.placeRelative(0, 0, zIndex = 1f - distance)
    }
}

/**
 * 轮播氛围底（优化17 隔离）：currentPage 只在这里读，翻页时只重组
 * 氛围底本身，不再拖整个轮播（含 Pager 页内容）一起重组。
 * 沉浸式：所有模式都铺当前海报模糊氛围底（裁在 Hero 内，不罩全页），
 * 海报色晕染到 Hero 边缘，切换时氛围随当前页走；模糊底只解码
 * 160px 小图，滑动时不逐帧全屏模糊大图。
 */
@Composable
private fun CarouselBackdrop(pager: PagerState, posters: List<Vod>) {
    CarouselBackdropCrossfade(pager, posters.map { it.vodBackdrop.ifBlank { it.vodPic } })
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
        Color(0xFF15181B).copy(alpha = .04f), Color(0xFF15181B).copy(alpha = .28f),
        Color(0xFF15181B).copy(alpha = .62f)))))
}

/** 轮播页码指示（优化17 隔离）：currentPage 只在这里读。 */
@Composable
private fun CarouselIndicator(pager: PagerState, count: Int, modifier: Modifier = Modifier) {
    val current = CarouselWindow.index(pager.currentPage, count)
    Text("${current + 1} / $count",
        modifier.padding(end = 8.dp, bottom = 1.dp)
            .semantics { contentDescription = "第${current + 1}张，共${count}张" }
            .clip(NightSailKeyShape).background(Color.Black.copy(alpha = .55f))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        color = Color.White.copy(alpha = .9f), style = MaterialTheme.typography.labelSmall)
}

/**
 * 轮播氛围底交叉淡化：当前页底图常显，前/后邻页底图按滑动偏移
 * 在图层阶段淡入（alpha 只在 graphicsLayer 读 offset，不逐帧重组），
 * 滑动时背景随手溶接、不再翻页硬切。底图只解码 160px 小图。
 */
@Composable
internal fun CarouselBackdropCrossfade(pager: PagerState, pics: List<String>) {
    if (pics.isEmpty()) return
    val context = LocalContext.current
    val current = pager.currentPage
    // direction: -1 上一页 / 0 当前 / 1 下一页
    for (direction in listOf(0, -1, 1)) {
        val pic = pics[CarouselWindow.index(current + direction, pics.size)]
        if (pic.isBlank()) continue
        val model = remember(context, pic) {
            dev.yingzhou.app.ui.imaging.CoverUrl.request(context, pic, targetPx = 160)
        }
        AsyncImage(model = model, contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(16.dp).graphicsLayer {
                val offset = pager.currentPageOffsetFraction
                alpha = .48f * when (direction) {
                    1 -> offset.coerceIn(0f, 1f)
                    -1 -> (-offset).coerceIn(0f, 1f)
                    else -> 1f
                }
            })
    }
}
