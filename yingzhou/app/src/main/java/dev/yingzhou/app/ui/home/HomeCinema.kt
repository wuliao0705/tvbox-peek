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
 * 搜索圆钮（大升级 32）：恒在吸顶分类轨右端，深滑后仍可达。
 * 旧宽胶囊（图标+「搜索」）在分类轨里吃掉约两格分类宽度，收回
 * 44dp 真圆钮与船舱钮同规格并排；主色实底保留最高频动作的层级，
 * 无障碍标签仍为「搜索」。
 */
@Composable
fun HomeSearchCircle(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier.size(44.dp).clip(CircleShape)
            .background(dev.yingzhou.app.ui.yzSelectedBrush(c.primary))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "搜索" },
        contentAlignment = Alignment.Center,
    ) {
        SvgIcon("search", null, Modifier.size(20.dp), tint = c.onPrimary)
    }
}

/**
 * Cinema Hero（大升级 32 首屏主打）：通栏大图置顶，标题/元信息/
 * 简介/立即观看/收藏压图下沿，问候语并入眉题一行（旧头卡已砍）。
 * [heightDp] 由调用方按屏高占比钳制，保证首屏内见分类轨与片目；
 * [interactive] 为假（布局预览）时不显收藏键、不写收藏数据；
 * [sourceId] 为当前站源 id，收藏与详情页同一口径落 LibraryStore。
 */
@Composable
fun HomeCinemaHero(
    items: List<Vod>,
    spec: HomeLayoutSpec,
    onOpen: (Vod) -> Unit,
    eyebrow: String = "",
    heightDp: Int = spec.heroHeightDp,
    interactive: Boolean = true,
    sourceId: String = "",
) {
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
            modifier = Modifier.fillMaxWidth().height(heightDp.dp).clip(shape)
                .semantics { contentDescription = "首页推荐轮播，共${count}部影片" },
        ) { page ->
            val vod = posters[CarouselWindow.index(page, count)]
            val displayName = vod.vodName.ifBlank { "未知片名" }
            val art = vod.vodBackdrop.ifBlank { vod.vodPic }
            val context = androidx.compose.ui.platform.LocalContext.current
            var artAttempt by remember(art) { mutableIntStateOf(0) }
            Box(
                Modifier.fillMaxSize().background(c.surfaceVariant)
                    .clickable(role = Role.Button) { onOpen(vod) }
                    .semantics { contentDescription = "查看影片：$displayName" },
            ) {
                if (art.isBlank()) PosterPlaceholder(Modifier.fillMaxSize(), displayName.take(4))
                else AsyncImage(
                    // 走 CoverUrl 统一解析（协议相对/@headers/Referer 重试），
                    // 按通栏大图定尺寸解码，不再原图直解；Hero 保留 crossfade。
                    model = remember(context, art, vod.vodPicHeaders, artAttempt) {
                        dev.yingzhou.app.ui.imaging.CoverUrl.request(
                            context, art, vod.vodPicHeaders, attempt = artAttempt,
                            onError = { if (artAttempt == 0) artAttempt = 1 },
                        ).newBuilder().size(1080, 810).build()
                    },
                    contentDescription = displayName,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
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
                val heroH = heightDp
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
                    // 问候眉题（旧头卡问候并入此处）；矮轮播藏眉题保标题。
                    if (eyebrow.isNotBlank() && heroH >= 260)
                        Text(eyebrow, color = c.onSurfaceVariant, fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                        if (interactive && vod.vodId.isNotBlank() && !vod.isFolder) {
                            HomeHeroFavoriteButton(vod, sourceId)
                        }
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

/**
 * 大图收藏键：与详情页同一 LibraryStore 口径（sourceId+vodId），
 * 点按真落盘、图标随真实收藏态切换；序列化与落盘走 IO 线程，
 * 不在主线程全量写收藏列表。文件夹条目不显（收藏语义只对片目）。
 */
@Composable
private fun HomeHeroFavoriteButton(vod: Vod, sourceId: String) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var favorite by remember(vod.vodId, sourceId) {
        mutableStateOf(
            runCatching { dev.yingzhou.app.AppGraph.library.isFavorite(sourceId, vod.vodId) }
                .getOrDefault(false)
        )
    }
    Box(
        Modifier.size(52.dp).clip(CircleShape)
            .background(c.surfaceContainerHigh.copy(alpha = .82f))
            .border(1.dp, c.outlineVariant.copy(alpha = .45f), CircleShape)
            .clickable(role = Role.Button) {
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val library = dev.yingzhou.app.AppGraph.library
                    val next = runCatching {
                        if (library.isFavorite(sourceId, vod.vodId)) {
                            library.removeFavorite(sourceId, vod.vodId)
                        } else {
                            library.addFavorite(
                                dev.yingzhou.app.data.LibraryStore.FavoriteEntry(
                                    sourceId = sourceId,
                                    vodId = vod.vodId,
                                    vodName = vod.vodName,
                                    vodPic = vod.vodPic,
                                    vodRemarks = vod.vodRemarks,
                                    typeName = vod.typeName,
                                    vodTag = vod.vodTag,
                                )
                            )
                        }
                        library.isFavorite(sourceId, vod.vodId)
                    }.getOrNull()
                    if (next != null) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            favorite = next
                        }
                    }
                }
            }
            .semantics {
                contentDescription = if (favorite) "取消收藏：${vod.vodName}" else "收藏：${vod.vodName}"
                selected = favorite
            },
        contentAlignment = Alignment.Center,
    ) {
        SvgIcon(
            if (favorite) "heart-filled" else "heart", null,
            tint = if (favorite) c.primary else c.onSurface, size = 22.dp,
        )
    }
}

/**
 * 板块横滑（大升级 32 多卡形）：标题 + 全部入口 + 横滑卡。
 * 卡形按货架序号轮换（HomeRules.railVariant）：海报 / 横卡 /
 * 榜单大数字，同一首页滑一屏能见到三种形态，不再每架同形。
 * 徽章均为真实数据（评分/画质/集数），不编造。
 */
@Composable
fun HomeSectionRail(section: HomeSection, onOpen: (Vod) -> Unit, onOpenAll: (() -> Unit)?, index: Int = 0) {
    val variant = HomeRules.railVariant(index)
    val keys = remember(section.items) { homePosterKeys(section.items) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 夜航货架头：编号+大字标题，「全部」键右端拇指区。
        NightShelfHeader(
            index = index,
            title = section.title.ifBlank { "精选" },
            meta = "${section.items.size} 部",
            actionLabel = if (onOpenAll != null) "全部" else "",
            onAction = onOpenAll,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(
                section.items,
                key = { i, _ -> keys[i] },
                contentType = { _, _ -> "rail-" + variant.name },
            ) { i, vod ->
                val onClick = remember(vod) { { onOpen(vod) } }
                when (variant) {
                    HomeRules.RailVariant.POSTER -> HomeRailCard(
                        vod, index = i, lead = i == 0,
                        // 海报大小错落：首张放大领航，其余奇偶高低错位。
                        modifier = Modifier.padding(top = when { i == 0 -> 0.dp; i % 2 == 0 -> 14.dp; else -> 6.dp }),
                        onClick = onClick,
                    )
                    HomeRules.RailVariant.LANDSCAPE -> HomeRailLandscapeCard(vod, onClick = onClick)
                    HomeRules.RailVariant.RANK -> HomeRailRankCard(vod, rank = i, onClick = onClick)
                }
            }
        }
    }
}

/** 货架封面图：统一 CoverUrl 解析+定尺寸解码，列表内关 crossfade。 */
@Composable
private fun HomeRailImage(vod: Vod, art: String, widthPx: Int, heightPx: Int, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val displayName = vod.vodName.ifBlank { "未知片名" }
    if (art.isBlank()) {
        PosterPlaceholder(modifier.background(c.surfaceVariant), displayName.take(4))
        return
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    var attempt by remember(art) { mutableIntStateOf(0) }
    AsyncImage(
        model = remember(context, art, vod.vodPicHeaders, attempt, widthPx, heightPx) {
            dev.yingzhou.app.ui.imaging.CoverUrl.request(
                context, art, vod.vodPicHeaders, attempt = attempt,
                onError = { if (attempt == 0) attempt = 1 },
            ).newBuilder().size(widthPx, heightPx).crossfade(false).build()
        },
        contentDescription = displayName,
        modifier = modifier.background(c.surfaceVariant),
        contentScale = ContentScale.Crop,
    )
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
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).shadow(6.dp, shape).clip(shape)) {
            HomeRailImage(vod, vod.vodPic, 270, 405, Modifier.fillMaxSize())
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

/** 横卡货架：16:9 横版图（backdrop 优先）+ 标题一行，与海报架形态拉开。 */
@Composable
private fun HomeRailLandscapeCard(vod: Vod, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val displayName = vod.vodName.ifBlank { "未知片名" }
    val shape = NightSailCardShape
    Column(
        modifier.width(208.dp)
            .semantics { contentDescription = "打开影片：$displayName" }
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).shadow(6.dp, shape).clip(shape)) {
            HomeRailImage(vod, vod.vodBackdrop.ifBlank { vod.vodPic }, 540, 304, Modifier.fillMaxSize())
            val badges = HomeRules.posterBadges(vod, limit = 2)
            if (badges.isNotEmpty()) Text(badges.joinToString("  "), color = Color.White, fontSize = 11.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).fillMaxWidth(.82f)
                    .clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = .58f))
                    .padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Text(displayName, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium, color = c.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val meta = listOf(vod.vodYear, vod.vodArea, HomeRules.episodeLabel(vod))
            .filter { it.isNotBlank() }.distinct().joinToString(" · ")
        if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 榜单货架：大名次数字 + 小海报 + 标题/元信息，名次即信息层级。 */
@Composable
private fun HomeRailRankCard(vod: Vod, rank: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val displayName = vod.vodName.ifBlank { "未知片名" }
    val shape = NightSailCardShape
    Row(
        modifier.width(224.dp)
            .semantics { contentDescription = "第${rank + 1}名，打开影片：$displayName" }
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            (rank + 1).toString(),
            fontSize = if (rank < 9) 44.sp else 32.sp,
            lineHeight = if (rank < 9) 44.sp else 32.sp,
            fontWeight = FontWeight.ExtraBold,
            color = if (rank < 3) c.primary else c.onSurfaceVariant.copy(alpha = .55f),
            maxLines = 1,
            modifier = Modifier.widthIn(min = 30.dp),
        )
        Box(Modifier.width(76.dp).aspectRatio(2f / 3f).shadow(6.dp, shape).clip(shape)) {
            HomeRailImage(vod, vod.vodPic, 180, 270, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(displayName, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold, color = c.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val score = HomeRules.heroScore(vod)
            val meta = listOfNotNull(
                score?.let { HomeRules.formatScore(it) + "分" },
                vod.vodYear.takeIf { it.isNotBlank() },
                HomeRules.episodeLabel(vod).takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelSmall,
                color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * 继续观看横滑（大升级 32）：真实历史进度卡，首屏分类轨下第一架。
 * 取材规则见 HomeRules.continueWatching（当前源/真播过/未看完）；
 * 点卡进详情续播（详情页按历史坐标恢复），「全部」进历史页。
 */
@Composable
fun HomeContinueRail(
    entries: List<dev.yingzhou.app.data.LibraryStore.HistoryEntry>,
    index: Int,
    onOpen: (dev.yingzhou.app.data.LibraryStore.HistoryEntry) -> Unit,
    onOpenAll: () -> Unit,
) {
    if (entries.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        NightShelfHeader(
            index = index,
            title = "继续观看",
            meta = "${entries.size} 部未看完",
            actionLabel = "全部",
            onAction = onOpenAll,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(
                entries,
                key = { it.sourceId + ":" + it.vodId },
                contentType = { "continue" },
            ) { entry ->
                val onClick = remember(entry) { { onOpen(entry) } }
                HomeContinueCard(entry, onClick = onClick)
            }
        }
    }
}

@Composable
private fun HomeContinueCard(
    entry: dev.yingzhou.app.data.LibraryStore.HistoryEntry,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val displayName = entry.vodName.ifBlank { "未知片名" }
    val shape = NightSailCardShape
    val progress = HomeRules.continueProgress(entry)
    Column(
        modifier.width(232.dp)
            .semantics { contentDescription = "继续观看：$displayName" }
            .clickable(role = Role.Button, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).shadow(6.dp, shape).clip(shape)) {
            HomeRailImage(
                Vod(vodId = entry.vodId, vodName = entry.vodName, vodPic = entry.vodPic),
                entry.vodPic, 540, 304, Modifier.fillMaxSize(),
            )
            // 播放圆钮压左下：这是续播入口不是普通海报，一眼可辨。
            Box(
                Modifier.align(Alignment.BottomStart).padding(8.dp).size(36.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = .55f)),
                contentAlignment = Alignment.Center,
            ) {
                SvgIcon("play", null, tint = Color.White, size = 18.dp)
            }
            // 真实进度条贴图底：时长未知时 progress=0 不画假条。
            if (progress > 0f) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .height(3.dp).background(Color.Black.copy(alpha = .45f)),
                ) {
                    Box(
                        Modifier.fillMaxWidth(progress).fillMaxHeight()
                            .background(c.primary),
                    )
                }
            }
        }
        Text(displayName, style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold, color = c.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val subtitle = HomeRules.continueSubtitle(entry)
        if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.labelSmall,
            color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
