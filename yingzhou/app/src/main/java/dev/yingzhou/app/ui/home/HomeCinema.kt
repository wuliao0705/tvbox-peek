package dev.yingzhou.app.ui.home
import androidx.compose.ui.draw.shadow

// 作者：无聊
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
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
import dev.yingzhou.app.ui.YzMotion
import dev.yingzhou.app.ui.rememberYzReducedMotion
import dev.yingzhou.app.ui.SvgIcon
import dev.yingzhou.app.ui.appearance.pageAppearanceColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 映舟首页新结构组件：站点胶囊 / 搜索圆钮 / Cinema Hero / 板块横滑。
 * 只借鉴参考图的优点（胶囊切换、大图渐变、板块横滑），布局按映舟自身结构重做：
 * 分类胶囊、筛选与工具条保留，主题规格（高度/圆角/字号/强调色）继续生效。
 */

@Composable
fun HomeSiteCapsule(site: String, group: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val displaySite = site.trim().ifBlank { "选择站源" }
    val meta = HomeRules.siteCapsuleMeta(displaySite, group)
    // 夜航：站源胶囊船头形（左上大圆、左下收尖），与主视觉同形呼应。
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomEnd = 24.dp, bottomStart = 8.dp)
    Row(
        modifier.heightIn(min = 44.dp).clip(shape)
            .background(pageAppearanceColor(true, c.surface).copy(alpha = .74f))
            .border(1.dp, c.outlineVariant.copy(alpha = .55f), shape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "当前站源：$displaySite，点击切换站源" }
            .padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomEnd = 14.dp, bottomStart = 5.dp)).background(c.primary.copy(alpha = .16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(displaySite.take(1), color = c.primary,
                fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        // 22轮14：站名弹性省略，分组/下拉箭头先占位恒可见（旧版
        // 长站名+长分组把箭头挤没）。
        Text(displaySite, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        if (meta.isNotBlank()) {
            Box(Modifier.width(1.dp).height(18.dp).background(c.outlineVariant.copy(alpha = dev.yingzhou.app.ui.YzAlpha.hairline)))
            Text(meta, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 84.dp))
        }
        SvgIcon("down", null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
    }
}

/**
 * 搜索键（拇指热区重排）：首页最高频动作，从 48dp 小圆钮升为右置宽胶囊
 * （图标+「搜索」文字、船头形），目标更大、不用猜图标；签名不变。
 */
@Composable
fun HomeSearchCircle(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.heightIn(min = 44.dp).clip(NightSailKeyShape)
            .background(dev.yingzhou.app.ui.yzSelectedBrush(c.primary))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "搜索" }
            .padding(start = 14.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        SvgIcon("search", null, Modifier.size(19.dp), tint = c.onPrimary)
        Text("搜索", style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold, color = c.onPrimary, maxLines = 1)
    }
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
    val reducedMotion = rememberYzReducedMotion()
    val life = LocalLifecycleOwner.current.lifecycle
    // 系统减少动画时停自动轮播，手滑与点指示器不受影响。
    if (YzMotion.carouselAutoPlayAllowed(count, reducedMotion) && !dragged) LaunchedEffect(pager, life) {
        life.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                delay(6000)
                if (pager.isScrollInProgress) continue
                if (pager.currentPage == pager.pageCount - 1) pager.scrollToPage(CarouselWindow.initial(count) - 1)
                pager.animateScrollToPage(pager.currentPage + 1)
            }
        }
    }
    val active = CarouselWindow.index(pager.currentPage, count)
    val shape = NightSailHeroShape
    val scope = rememberCoroutineScope()
    Column {
        HorizontalPager(
            state = pager, beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxWidth().height(spec.heroHeightDp.dp).clip(shape)
                .semantics { contentDescription = "首页推荐轮播，共${count}部影片" },
        ) { page ->
            val vod = posters[CarouselWindow.index(page, count)]
            val displayName = vod.vodName.ifBlank { "未知片名" }
            val art = vod.vodBackdrop.ifBlank { vod.vodPic }
            Box(
                Modifier.fillMaxSize().background(c.surfaceVariant)
                    .clickable(role = Role.Button) { onOpen(vod) }
                    .semantics { contentDescription = "查看影片：$displayName" },
            ) {
                if (art.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
                else AsyncImage(art, displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                // 上部轻压暗保胶囊可读，下部渐变融入页面背景（浅/深色自适应）。
                // 渐变后移：信息层只压底部约三分之一，上部封面保持干净。
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = .10f),
                    .34f to Color.Transparent,
                    .68f to c.background.copy(alpha = .18f),
                    .88f to c.background.copy(alpha = .72f),
                    1f to c.background.copy(alpha = .92f),
                )))
                // 矮轮播(主题可调至140dp)收信息层：<260dp 藏简介、<190dp 标题单行，
                // 否则标题+简介+按钮约190dp 溢出裁切并盖满封面。
                val heroH = spec.heroHeightDp
                // 编号索引：当前张次幽灵大字压右上，水痕斜线托底。
                Column(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 16.dp),
                    horizontalAlignment = Alignment.End) {
                    Text(nightIndexText(CarouselWindow.index(page, count)),
                        fontSize = 34.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold,
                        color = Color.White.copy(alpha = .55f), maxLines = 1)
                    NightWake(Modifier.width(44.dp).height(9.dp), color = Color.White)
                }
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = if (heroH < 190) 10.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(displayName, fontSize = (27f * spec.fontScale).sp,
                        lineHeight = (32f * spec.fontScale).sp, fontWeight = FontWeight.ExtraBold, letterSpacing = .4.sp,
                        color = c.onBackground, maxLines = if (heroH < 190) 1 else 2, overflow = TextOverflow.Ellipsis)
                    val meta = HomeRules.heroMeta(vod)
                    val score = HomeRules.heroScore(vod)
                    if (score != null || meta.isNotEmpty()) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (score != null) dev.yingzhou.app.ui.YzRating(
                            HomeRules.formatScore(score), tint = c.onBackground)
                        if (meta.isNotEmpty()) Text(meta.joinToString("  /  "),
                            color = c.onSurfaceVariant, fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                    }
                    val overview = if (heroH >= 260) HomeRules.overview(vod) else ""
                    if (overview.isNotBlank()) Text(overview, color = c.onSurfaceVariant,
                        fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    // 按键重排：豆瓣/集数等信息靠左，「立即观看」主行动落右下拇指热区。
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 22轮15：豆瓣/集数信息弹性省略，不挤「立即观看」。
                        HomeRules.doubanBadge(vod)?.let { badge ->
                            Text(badge, color = c.onSurfaceVariant, fontSize = 12.sp,
                                fontWeight = FontWeight.Medium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 130.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(c.surfaceVariant.copy(alpha = .7f))
                                    .padding(horizontal = 7.dp, vertical = 3.dp))
                        }
                        HomeRules.episodeLabel(vod).takeIf { it.isNotBlank() }?.let { label ->
                            Text(label, color = c.onSurfaceVariant, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false))
                        }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = { onOpen(vod) }, shape = NightSailKeyShape, modifier = Modifier.heightIn(min = 52.dp),
                            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp)) {
                            SvgIcon("play", null, Modifier.size(18.dp), tint = c.onPrimary)
                            Spacer(Modifier.width(6.dp))
                            Text("立即观看", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        if (count > 1) BoxWithConstraints(
            Modifier.fillMaxWidth().padding(top = 2.dp, end = 6.dp)) {
        // 22轮15：指示器每格按可用宽算（24–40dp），小窗不再溢出；
        // 旧版 minimumInteractive 强制 48dp×6 张超宽。
        val segWidth = ((maxWidth - 76.dp) / count).coerceIn(24.dp, 40.dp)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${nightIndexText(active)} / ${count.toString().padStart(2, '0')}",
                fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                color = c.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
            repeat(count) { i ->
                Box(
                    Modifier.size(width = segWidth, height = 32.dp)
                        .semantics {
                            contentDescription = "第${i + 1}张，共${count}张"
                            selected = i == active
                        }
                        .clickable(role = Role.Button) {
                            scope.launch {
                                pager.animateScrollToPage(CarouselWindow.initial(count) + i)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(width = if (i == active) 16.dp else 5.dp, height = 5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (i == active) c.onSurfaceVariant else c.onSurface.copy(alpha = .22f)),
                    )
                }
            }
        }
        }
    }
}

/** 板块横滑：标题 + 全部入口 + 海报横滑卡（评分/画质/集数徽章均为真实数据）。 */
@Composable
fun HomeSectionRail(section: HomeSection, onOpen: (Vod) -> Unit, onOpenAll: (() -> Unit)?, index: Int = 0) {
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 夜航货架头：编号+大字标题，「全部」键右端拇指区。
        NightShelfHeader(
            index = index,
            title = section.title.ifBlank { "精选" },
            meta = "${section.items.size} 部",
            actionLabel = if (onOpenAll != null) "全部" else "",
            onAction = onOpenAll,
        )
        // 海报大小错落：首张放大领航，其余奇偶高低错位（顶部留白交替）。
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(section.items, key = { _, it -> it.vodId.ifBlank { it.vodName } }, contentType = { _, _ -> "poster" }) { i, vod ->
                HomeRailCard(vod, index = i, lead = i == 0,
                    modifier = Modifier.padding(top = when { i == 0 -> 0.dp; i % 2 == 0 -> 14.dp; else -> 6.dp })) { onOpen(vod) }
            }
        }
    }
}

@Composable
private fun HomeRailCard(vod: Vod, index: Int = -1, lead: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val displayName = vod.vodName.ifBlank { "未知片名" }
    val shape = NightSailCardShape
    Column(
        modifier.width(if (lead) 134.dp else 112.dp)
            .semantics { contentDescription = "打开影片：$displayName" }
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).shadow(6.dp, shape).clip(shape).background(c.surfaceVariant)) {
            if (vod.vodPic.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
            else AsyncImage(vod.vodPic, displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            val badges = HomeRules.posterBadges(vod, limit = 2)
            if (index >= 0) NightIndexBadge(index, Modifier.align(Alignment.TopStart).padding(6.dp))
            if (badges.isNotEmpty()) Text(badges.joinToString("  "), color = Color.White, fontSize = 11.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).fillMaxWidth(.82f)
                    .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Text(displayName, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, color = c.onSurface,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val meta = listOf(vod.vodYear, vod.vodArea).filter { it.isNotBlank() }.joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
