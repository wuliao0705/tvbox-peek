package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.ui.PosterPlaceholder
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * 映舟首页新结构组件：站点胶囊 / 搜索圆钮 / Cinema Hero / 板块横滑。
 * 只借鉴参考图的优点（胶囊切换、大图渐变、板块横滑），布局按映舟自身结构重做：
 * 分类胶囊、筛选与工具条保留，主题规格（高度/圆角/字号/强调色）继续生效。
 */

@Composable
fun HomeSiteCapsule(site: String, group: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val meta = HomeRules.siteCapsuleMeta(site, group)
    val shape = RoundedCornerShape(24.dp)
    Row(
        modifier.heightIn(min = 48.dp).shadow(2.dp, shape, clip = false).clip(shape)
            .background(pageAppearanceColor(true, c.surface).copy(alpha = .92f))
            .border(.5.dp, c.outlineVariant.copy(alpha = .6f), shape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "当前站源：$site，点击切换" }
            .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(c.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(site.trim().take(1).ifBlank { "映" }, color = c.onPrimaryContainer,
                fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
        Text(site, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp))
        if (meta.isNotBlank()) {
            Box(Modifier.width(1.dp).height(18.dp).background(c.outlineVariant.copy(alpha = .7f)))
            Text(meta, style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 84.dp))
        }
        SvgIcon("down", null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
    }
}

@Composable
fun HomeSearchCircle(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.size(48.dp).shadow(2.dp, CircleShape, clip = false).clip(CircleShape)
            .background(pageAppearanceColor(true, c.surface).copy(alpha = .92f))
            .border(.5.dp, c.outlineVariant.copy(alpha = .6f), CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "搜索" },
        contentAlignment = Alignment.Center,
    ) { SvgIcon("search", null, Modifier.size(22.dp), tint = c.onSurface) }
}

/** Cinema Hero：大图渐变融入页面背景，真实评分/豆瓣分/简介，自动轮播可手滑。 */
@Composable
fun HomeCinemaHero(items: List<Vod>, spec: HomeLayoutSpec, onOpen: (Vod) -> Unit) {
    val posters = remember(items) { HomeRules.heroItems(items) }
    if (posters.isEmpty()) return
    val c = MaterialTheme.colorScheme
    val count = posters.size
    val pager = rememberPagerState(initialPage = CarouselWindow.initial(count)) { CarouselWindow.pages(count) }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val life = LocalLifecycleOwner.current.lifecycle
    if (count > 1 && !dragged) LaunchedEffect(pager, life) {
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                delay(5000)
                if (pager.isScrollInProgress) continue
                if (pager.currentPage == pager.pageCount - 1) pager.scrollToPage(CarouselWindow.initial(count) - 1)
                pager.animateScrollToPage(pager.currentPage + 1)
            }
        }
    }
    val active = CarouselWindow.index(pager.currentPage, count)
    val shape = RoundedCornerShape((spec.radiusDp + 8).dp)
    Column {
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth().height(spec.heroHeightDp.dp).clip(shape),
        ) { page ->
            val vod = posters[CarouselWindow.index(page, count)]
            val art = vod.vodBackdrop.ifBlank { vod.vodPic }
            Box(Modifier.fillMaxSize().background(c.surfaceVariant).clickable { onOpen(vod) }) {
                if (art.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), vod.vodName.take(4))
                else AsyncImage(art, vod.vodName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                // 上部轻压暗保胶囊可读，下部渐变融入页面背景（浅/深色自适应）。
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .18f),
                    .28f to Color.Transparent,
                    .58f to c.background.copy(alpha = .25f),
                    .82f to c.background.copy(alpha = .88f),
                    1f to c.background,
                )))
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(vod.vodName, fontSize = (27f * spec.fontScale).sp,
                        lineHeight = (33f * spec.fontScale).sp, fontWeight = FontWeight.Bold,
                        color = c.onBackground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val meta = HomeRules.heroMeta(vod)
                    val score = HomeRules.heroScore(vod)
                    if (score != null || meta.isNotEmpty()) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (score != null) Text("★ ${HomeRules.formatScore(score)}",
                            color = c.primary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        if (meta.isNotEmpty()) Text(meta.joinToString("  /  "),
                            color = c.onSurfaceVariant, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val overview = HomeRules.overview(vod)
                    if (overview.isNotBlank()) Text(overview, color = c.onSurfaceVariant,
                        fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(onClick = { onOpen(vod) }, shape = RoundedCornerShape(22.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                            SvgIcon("play", null, Modifier.size(18.dp), tint = c.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("立即观看", fontWeight = FontWeight.SemiBold)
                        }
                        HomeRules.doubanBadge(vod)?.let { badge ->
                            Text(badge, color = Color.White, fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                    .background(Color(0xFF00B51D))
                                    .padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                        HomeRules.episodeLabel(vod).takeIf { it.isNotBlank() }?.let { label ->
                            Text(label, color = c.onSurfaceVariant, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        if (count > 1) Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(count) { i ->
                Box(Modifier.padding(horizontal = 3.dp)
                    .size(width = if (i == active) 22.dp else 6.dp, height = 6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (i == active) c.primary else c.onSurface.copy(alpha = .28f)))
            }
        }
    }
}

/** 板块横滑：标题 + 全部入口 + 海报横滑卡（评分/画质/集数徽章均为真实数据）。 */
@Composable
fun HomeSectionRail(section: HomeSection, onOpen: (Vod) -> Unit, onOpenAll: (() -> Unit)?) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(section.title, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                color = c.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            if (onOpenAll != null) TextButton(onClick = onOpenAll,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                Text("全部", color = c.onSurfaceVariant)
                SvgIcon("chevron", null, Modifier.size(16.dp), tint = c.onSurfaceVariant)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(section.items, key = { it.vodId.ifBlank { it.vodName } }) { vod ->
                HomeRailCard(vod) { onOpen(vod) }
            }
        }
    }
}

@Composable
private fun HomeRailCard(vod: Vod, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.width(118.dp).clickable(onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(c.surfaceVariant)) {
            if (vod.vodPic.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), vod.vodName.take(4))
            else AsyncImage(vod.vodPic, vod.vodName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            val badges = HomeRules.posterBadges(vod, limit = 2)
            if (badges.isNotEmpty()) Box(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .72f))))
                    .padding(start = 7.dp, end = 7.dp, top = 16.dp, bottom = 6.dp),
            ) {
                Text(badges.joinToString("  "), color = Color.White, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(vod.vodName, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, color = c.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = listOf(vod.vodYear, vod.vodArea).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
