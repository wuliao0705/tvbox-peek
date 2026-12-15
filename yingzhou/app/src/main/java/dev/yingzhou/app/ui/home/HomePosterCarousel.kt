package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.blur
import androidx.compose.ui.zIndex
import kotlin.math.abs
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.PosterPlaceholder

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
        BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(spec.radiusDp.dp))) {
            val portrait = spec.heroStyle == "portrait" || spec.heroStyle == "coverflow"
            val layered = portrait || spec.heroStyle == "stacked"
            val flat = spec.heroStyle == "flat"
            val cardWidth = when {
                portrait -> (spec.heroHeightDp.dp * (2f / 3f)).coerceAtMost(maxWidth * .54f)
                layered -> (maxWidth * .82f).coerceAtMost(500.dp)
                flat -> (maxWidth * .8f).coerceAtMost(400.dp)
                else -> maxWidth
            }
            val height = spec.heroHeightDp.dp
            val side = if (flat) 0.dp else ((maxWidth - cardWidth) / 2).coerceAtLeast(0.dp)
            val active = posters[CarouselWindow.index(pager.currentPage, posters.size)]
            Box(Modifier.fillMaxWidth().height(height + 22.dp)) {
                // Poster colour is clipped to the hero; no whole-page image overlay.
                if (layered) {
                    if (active.vodPic.isNotBlank()) AsyncImage(model = active.vodPic, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(16.dp).graphicsLayer { alpha = .48f })
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                        Color(0xFF15181B).copy(alpha = .08f), Color(0xFF15181B).copy(alpha = .42f),
                        Color(0xFF15181B).copy(alpha = .76f)))))
                }
                HorizontalPager(state = pager, contentPadding = PaddingValues(start = side, end = side),
                    pageSize = PageSize.Fixed(cardWidth), pageSpacing = if (layered) (-26).dp else 10.dp,
                    beyondViewportPageCount = 2, modifier = Modifier.fillMaxWidth().height(height)) { index ->
                    val vod = posters[CarouselWindow.index(index, posters.size)]
                    val distance = abs((pager.currentPage - index) + pager.currentPageOffsetFraction).coerceIn(0f, 1f)
                    val shape = RoundedCornerShape(spec.radiusDp.dp)
                    Box(Modifier.fillMaxWidth().height(height).zIndex(1f - distance)
                        .graphicsLayer {
                            scaleX = if (layered) 1f - distance * .10f else 1f
                            scaleY = if (layered) 1f - distance * .18f else 1f
                            transformOrigin = TransformOrigin(.5f, 1f)
                        }.clip(shape)
                        .then(if (spec.borderWidthDp > 0f) Modifier.border(spec.borderWidthDp.dp, Color.White.copy(alpha = .4f), shape) else Modifier)
                        .background(MaterialTheme.colorScheme.surfaceVariant).clickable { onOpen(vod) }) {
                        if (vod.vodPic.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), vod.vodName.take(4))
                        else AsyncImage(model = vod.vodPic, contentDescription = vod.vodName,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent,
                            .46f to Color.Transparent, 1f to Color(0xFF080E10).copy(alpha = .94f))))
                        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 11.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(vod.vodName, style = MaterialTheme.typography.titleSmall.copy(fontSize = (15f * spec.fontScale).sp, lineHeight = (19f * spec.fontScale).sp),
                                fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (vod.vodRemarks.isNotBlank()) Text(vod.vodRemarks, color = Color.White.copy(alpha = .88f),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = (11f * spec.fontScale).sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text("${CarouselWindow.index(pager.currentPage, posters.size) + 1} / ${posters.size}",
                    Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 1.dp)
                        .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = .88f))
                        .padding(horizontal = 8.dp, vertical = 1.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
