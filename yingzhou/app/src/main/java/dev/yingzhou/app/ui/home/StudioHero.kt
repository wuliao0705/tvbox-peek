package dev.yingzhou.app.ui.home

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.PosterPlaceholder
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
internal fun StudioHero(items: List<Vod>, spec: HomeLayoutSpec, onOpen: (Vod) -> Unit) {
    val d = spec.detail
    val mode = spec.heroStyle
    val count = items.size
    val pager = rememberPagerState(initialPage = CarouselWindow.initial(count)) { CarouselWindow.pages(count) }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val life = LocalLifecycleOwner.current.lifecycle
    val interval = d.n("heroIntervalSec")
    if (count > 1 && interval > 0 && !dragged) LaunchedEffect(pager, life, interval) {
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                delay((interval * 1000).toLong().coerceAtLeast(1000L))
                if (pager.isScrollInProgress) continue
                if (pager.currentPage == pager.pageCount - 1) pager.scrollToPage(CarouselWindow.initial(count) - 1)
                pager.animateScrollToPage(pager.currentPage + 1)
            }
        }
    }
    val active = CarouselWindow.index(pager.currentPage, count)
    val elevated = d.n("heroShadowDp").dp
    val curve = RoundedCornerShape(d.n("heroRadiusDp",spec.radiusDp.toFloat()).dp)
    val layered = mode in setOf("portrait", "stacked", "deck")
    val ink = d.tint("heroInk", Color.White)
    val shade = if (ink.luminance() > .23f) Color.Black else Color.White
    val dim = d.n("heroDim")
    Column {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = elevated / 2)) {
            val height = spec.heroHeightDp.dp
            val width = when {
                d.has("heroWidth") -> maxWidth * d.n("heroWidth")
                mode == "portrait" -> minOf(height * .67f, maxWidth * .65f)
                mode == "deck" -> maxWidth * .64f
                mode == "stacked" || mode == "flat" -> maxWidth * .82f
                else -> maxWidth
            }.coerceAtLeast(1.dp)
            val gutter = if (mode == "flat") 0.dp else ((maxWidth-width)/2).coerceAtLeast(0.dp)
            val gap = d.n("heroGapDp", if (layered) -24f else 8f).dp.coerceAtLeast(1.dp-width)
            if (layered || mode == "immersive") Box(Modifier.fillMaxWidth().height(height).clip(curve)) {
                AsyncImage(items[active].vodPic, null, Modifier.fillMaxSize().blur(18.dp).alpha(.54f), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(shade.copy(.28f)))
            }
            HorizontalPager(pager, Modifier.fillMaxWidth().height(height),
                contentPadding = PaddingValues(horizontal = gutter), pageSize = PageSize.Fixed(width),
                pageSpacing = gap, beyondViewportPageCount = if (layered) 2 else 1) { page ->
                val vod = items[CarouselWindow.index(page, count)]
                val offset = (page - pager.currentPage - pager.currentPageOffsetFraction).coerceIn(-1f,1f)
                val dist = abs(offset)
                Box(Modifier.fillMaxSize().zIndex(1f-dist).graphicsLayer {
                    val deck = mode == "deck"
                    scaleX = if (layered) 1f - .11f * dist else 1f
                    scaleY = if (layered) 1f - .17f * dist else 1f
                    if (deck) { rotationZ = 7f * offset; translationY = size.height * .03f * dist }
                    if (mode == "immersive") alpha = 1f - .25f * dist
                }.shadow(elevated, curve).clip(curve).background(MaterialTheme.colorScheme.surfaceVariant)
                    .then(if (spec.borderWidthDp > 0f) Modifier.border(spec.borderWidthDp.dp, ink.copy(.24f), curve) else Modifier)
                    .clickable { onOpen(vod) }) {
                    val split = mode == "split" && width >= 212.dp
                    if (split) Box(Modifier.fillMaxSize().background(shade.copy(dim)))
                    val pic = Modifier.fillMaxHeight().fillMaxWidth(if (split) .42f else 1f)
                    if (vod.vodPic.isBlank()) PosterPlaceholder(pic, vod.vodName.take(4))
                    else AsyncImage(vod.vodPic, null, pic, contentScale = ContentScale.Crop)
                    if (!split) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        0f to Color.Transparent, (if (mode == "immersive") .15f else .4f) to Color.Transparent,
                        1f to shade.copy(dim))))
                    val block = if (split) Alignment.CenterEnd else Alignment.BottomStart
                    Column(Modifier.align(block).fillMaxWidth(if (split) .58f else 1f).padding(if (mode == "immersive") 18.dp else 11.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        HeroText(vod.vodName,d.n("heroTitleSp")*spec.fontScale,ink,d,2)
                        val label = listOf(vod.vodRemarks, vod.typeName, vod.vodYear).filter { it.isNotBlank() }.distinct().joinToString(" · ")
                        if (label.isNotBlank()) HeroText(label,d.n("heroMetaSp")*spec.fontScale,ink,d,1)
                        if (split && height >= 185.dp && vod.vodContent.isNotBlank()) HeroText(vod.vodContent.take(300).replace(Regex("<[^>]*>"), ""),d.n("heroMetaSp"),ink,d,3)
                    }
                }
            }
        }
        val c = MaterialTheme.colorScheme
        if (count > 1 && d.s("indicator") != "none") Row(Modifier.fillMaxWidth().heightIn(min = 22.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            when (d.s("indicator")) {
                "dots" -> repeat(count) { i -> Box(Modifier.padding(2.dp).size(if (i==active) 16.dp else 5.dp,5.dp)
                    .background(if(i==active) c.primary else c.onSurface.copy(.32f),RoundedCornerShape(3.dp))) }
                "bar" -> Box(Modifier.width(104.dp).height(3.dp).background(c.onSurface.copy(.18f))) {
                    Box(Modifier.offset(x = 104.dp * active / count).width(104.dp / count).fillMaxHeight().background(c.primary))
                }
                else -> Text("${active+1} / $count",Modifier.background(c.surface.copy(.85f),RoundedCornerShape(10.dp)).padding(horizontal=8.dp),color=c.onSurface,style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun HeroText(value: String, size: Float, ink: Color, d: HomeDetail, lines: Int) {
    Text(value,Modifier.fillMaxWidth(),fontSize=size.sp,lineHeight=(size*1.28f).sp,
        fontWeight=if(lines==2) FontWeight.Bold else FontWeight.Medium,textAlign=d.align("heroAlign"),
        color=ink, maxLines=lines,overflow=TextOverflow.Ellipsis,
        style=MaterialTheme.typography.bodyMedium.copy(shadow=Shadow(if(ink.luminance()>.23f) Color.Black else Color.White,blurRadius=5f)))
}
