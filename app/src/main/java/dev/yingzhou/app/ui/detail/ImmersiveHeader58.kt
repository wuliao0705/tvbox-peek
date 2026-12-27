package dev.yingzhou.app.ui.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.yingzhou.app.music.MusicCoverColor
import dev.yingzhou.app.ui.CinemaFeelRules
import dev.yingzhou.app.ui.appGlyph
import dev.yingzhou.app.ui.cinemaBackdropMotion
import dev.yingzhou.app.ui.cinemaVignetteBrush
import dev.yingzhou.app.ui.YzMarqueeRules
import dev.yingzhou.app.ui.YzMarqueeText
import dev.yingzhou.app.ui.rememberYzReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// 作者：无聊
/**
 * 优化58 路2：详情/播放合并沉浸头部。
 *
 * 一套头部两处用：详情页（hero 海报区下沿）与播放下半区（视频下方）
 * 共用 [ImmersiveTitleHeader]，不再两套标题/元信息/评分/简介长相；
 * 重复小海报（详情 54dp / 播放 76×108）删除，海报只作全屏背景出现一次。
 * 背景由 [ImmersivePosterBackground] 铺满信息区：backdrop/海报 Crop +
 * 压暗渐变 + 海报取色（复用 [MusicCoverColor.dominant]，与音乐页同算法）
 * 染信息区；无图/取色失败用片名哈希受控色相兜底，不生成假海报。
 * 徽章四色克制（中性/银/金/品牌），无数据整项消失、不写「暂无」；
 * 标题与简介默认完整展开，长简介可由用户主动收起。
 */

/**
 * 徽章色语义：中性=普通信息，银=次级规格，金=真实高规格，品牌=评分/选中；
 * 施工59 详情徽章行另加实心金=豆瓣分、玻璃=TMDB 分/规格、状态蓝=连载状态
 * （播放下半区仍走旧四色，新增三色只由 DetailBadgeRules 产出）。
 */
internal enum class HeaderBadgeKind {
    NEUTRAL, SILVER, GOLD, BRAND, GOLD_FILLED, GLASS, STATUS_BLUE,
    // 九门式平台徽章：平台名色块+分数（TMDB 青/豆瓣绿/IMDb 黄/烂番茄红）。
    PLATFORM_TMDB, PLATFORM_DOUBAN, PLATFORM_IMDB, PLATFORM_RT, PLATFORM_META,
}

internal data class HeaderBadge(
    val label: String,
    val kind: HeaderBadgeKind,
    /** 评分徽章单独走盲开遮罩，其余徽章不连带被遮。 */
    val isRating: Boolean = false,
)

/** 沉浸头部纯逻辑（单测覆盖）：徽章组装、画质解析、取色钳制、哈希兜底。 */
internal object ImmersiveHeaderRules {

    // 规格 token 正则：只认明写规格；中文「高清/蓝光」不算规格不命中。
    private val dolbyVision =
        Regex("(?i)dolby\\s*vision|\\bdovi\\b|杜比视界")
    private val hdr = Regex("(?i)\\bhdr(10\\+?|\\+)?\\b")
    private val uhd = Regex("(?i)\\b(4k|2160p|uhd)\\b")
    private val fhd = Regex("(?i)\\b(1080p|fhd)\\b")
    private val hd = Regex("(?i)\\b(720p|576p|480p|hd)\\b")

    /**
     * 画质徽章只认来源文本里明写的规格 token（备注/类型/集名/线路名），
     * 没写就不猜、不摆；金只给确认的高规格（DV/HDR/4K），银给 1080P 以下。
     */
    fun qualityBadge(sources: List<String>): HeaderBadge? {
        val text = sources.joinToString(" ") { it.trim() }
        if (text.isBlank()) return null
        return when {
            dolbyVision.containsMatchIn(text) ->
                HeaderBadge("Dolby Vision", HeaderBadgeKind.GOLD)
            hdr.containsMatchIn(text) ->
                HeaderBadge("HDR", HeaderBadgeKind.GOLD)
            uhd.containsMatchIn(text) ->
                HeaderBadge("4K", HeaderBadgeKind.GOLD)
            fhd.containsMatchIn(text) ->
                HeaderBadge("1080P", HeaderBadgeKind.SILVER)
            hd.containsMatchIn(text) -> {
                val label = hd.find(text)?.groupValues?.getOrNull(1)
                    ?.uppercase() ?: "720P"
                HeaderBadge(label, HeaderBadgeKind.SILVER)
            }
            else -> null
        }
    }

    /** 全部规格徽章（一项一枚）：分辨率/HDR/编码/音频/字幕/评级都显。 */
    fun qualityBadges(sources: List<String>): List<HeaderBadge> =
        BadgeTokenRules.specLabels(sources).map { label ->
            HeaderBadge(label, if (label in setOf(
                    "4K", "杜比视界", "HDR", "杜比全景声"))
                HeaderBadgeKind.GOLD else HeaderBadgeKind.SILVER)
        }

    /**
     * 徽章行组装（哥哥口径：真实识别到的都显示，不折叠 +N，
     * 头部 FlowRow 自动换行）：年份/类型/集数/产地/全部评分/
     * 全部规格（+短备注状态）。无数据整项消失；单集电影不摆「共1集」。
     * [ratingLabel] 为旧单评分入参，与 [ratingLabels] 合并去重。
     */
    fun buildBadges(
        year: String,
        typeLabel: String,
        episodeCount: Int,
        ratingLabel: String?,
        qualitySources: List<String>,
        remarks: String = "",
        ratingLabels: List<String> = emptyList(),
        area: String = "",
    ): List<HeaderBadge> {
        val badges = mutableListOf<HeaderBadge>()
        detailYearLabel(year).takeIf { it.isNotBlank() }?.let {
            badges += HeaderBadge(it, HeaderBadgeKind.NEUTRAL)
        }
        cleanDetailMeta(typeLabel).takeIf { it.isNotBlank() && it.length <= 14 }?.let {
            badges += HeaderBadge(it, HeaderBadgeKind.NEUTRAL)
        }
        BadgeTokenRules.areaLabel(area)?.let {
            badges += HeaderBadge(it, HeaderBadgeKind.NEUTRAL)
        }
        val cleanRemarks = cleanDetailMeta(remarks)
        when {
            episodeCount > 1 -> badges +=
                HeaderBadge("共 $episodeCount 集", HeaderBadgeKind.NEUTRAL)
            cleanRemarks.contains("完结") ->
                badges += HeaderBadge("已完结", HeaderBadgeKind.NEUTRAL)
            episodeCount <= 0 && cleanRemarks.length in 1..10 &&
                qualityBadge(listOf(cleanRemarks)) == null ->
                badges += HeaderBadge(cleanRemarks, HeaderBadgeKind.NEUTRAL)
        }
        (listOfNotNull(ratingLabel) + ratingLabels)
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .forEach {
                badges += HeaderBadge(it, HeaderBadgeKind.BRAND, isRating = true)
            }
        badges += qualityBadges(qualitySources)
        // 短备注状态（如「独家」）只在不与集数/规格重复时补一枚。
        if (episodeCount > 1 && cleanRemarks.length in 1..6 &&
            !cleanRemarks.contains("集") &&
            qualityBadge(listOf(cleanRemarks)) == null &&
            badges.none { it.label == cleanRemarks }
        ) badges += HeaderBadge(cleanRemarks, HeaderBadgeKind.NEUTRAL)
        return badges.distinctBy { it.label }
    }

    /**
     * 取色钳制：主色先向灰收 45% 压色度，再把最亮通道钳进暗场区间
     * （先压色度再压亮度，避免整页被海报色铺满或压成脏灰）。
     * 输入/输出均为不透明 ARGB。
     */
    fun ambientArgb(dominant: Int): Int {
        val r = (dominant ushr 16) and 0xFF
        val g = (dominant ushr 8) and 0xFF
        val b = dominant and 0xFF
        val gray = (r + g + b) / 3f
        fun desat(c: Int) = c * 0.55f + gray * 0.45f
        val dr = desat(r); val dg = desat(g); val db = desat(b)
        val max = maxOf(dr, dg, db)
        if (max <= 0f) return 0xFF10141A.toInt()
        val target = (max * 0.38f).coerceIn(42f, 78f)
        val scale = target / max
        fun channel(c: Float) = (c * scale).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(dr) shl 16) or
            (channel(dg) shl 8) or channel(db)
    }

    /** 无图兜底色相族（受控低饱和暗色，同片恒定，不随机）。 */
    private val hashFamilies = intArrayOf(
        0xFF16232B.toInt(), // 青蓝
        0xFF1B2430.toInt(), // 石板蓝
        0xFF221E2E.toInt(), // 灰紫
        0xFF1C2822.toInt(), // 灰绿
        0xFF2A2018.toInt(), // 暖铜
        0xFF241C26.toInt(), // 雾紫
    )

    fun hashAmbientArgb(title: String): Int {
        val key = title.trim()
        if (key.isEmpty()) return 0xFF0B0E13.toInt()
        var hash = 0
        for (ch in key) hash = hash * 31 + ch.code
        return hashFamilies[(hash and Int.MAX_VALUE) % hashFamilies.size]
    }

    /** 折叠态是单行跑马灯预览：超过约一行（42 字）就给展开钮，
     *  展开后全文多行静态读；更短的简介一屏看全不摆钮。
     *  （此前只引用未定义：整包编译断链。） */
    const val OVERVIEW_COLLAPSE_MIN_CHARS = 42

    fun overviewCollapseVisible(overview: String): Boolean =
        overview.trim().length > OVERVIEW_COLLAPSE_MIN_CHARS
}

/**
 * 海报取色：候选链逐条 Coil 取 64px 小图（走 CoverUrl 请求口径，
 * 带源站请求头），像素喂 [MusicCoverColor.dominant] 后钳制为暗场氛围色；
 * 全失败/无图退片名哈希色。异步不阻塞首帧/起播，换片 260ms 交叉淡化。
 */
@Composable
internal fun rememberImmersiveAmbient(
    candidates: List<String>,
    title: String,
): Color {
    val context = LocalContext.current.applicationContext
    val fallback = remember(title) {
        Color(ImmersiveHeaderRules.hashAmbientArgb(title))
    }
    var ambient by remember(candidates, title) { mutableStateOf(fallback) }
    LaunchedEffect(candidates, title) {
        ambient = fallback
        for (url in candidates) {
            if (url.isBlank()) continue
            val argb = runCatching {
                val result = coil.Coil.imageLoader(context).execute(
                    dev.yingzhou.app.ui.imaging.CoverUrl
                        .request(context, url, targetPx = 64)
                        .newBuilder().allowHardware(false).build())
                val bitmap = (result.drawable as?
                    android.graphics.drawable.BitmapDrawable)?.bitmap
                    ?: return@runCatching null
                withContext(Dispatchers.Default) {
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width,
                        0, 0, bitmap.width, bitmap.height)
                    MusicCoverColor.dominant(pixels)
                        ?.let { ImmersiveHeaderRules.ambientArgb(it) }
                }
            }.getOrNull()
            if (argb != null) {
                ambient = Color(argb)
                break
            }
        }
    }
    val animated by animateColorAsState(
        ambient, animationSpec = tween(260), label = "immersiveAmbient")
    return animated
}

/**
 * 全屏沉浸背景 + 暗场主题：海报铺满信息区、压暗渐变溶进取色氛围底，
 * 内容区强制暗场配色（浅色主题进详情/播放信息区不闪白、文字对比
 * 不靠取色运气）。只包信息区，不碰视频画面本身。
 */
@Composable
internal fun ImmersivePosterBackground(
    candidates: List<String>,
    title: String,
    modifier: Modifier = Modifier,
    // 上滑联动（电影氛围）：传详情列表状态后背景随滚动缩放回收/
    // 视差上移/渐隐溶入氛围底；不传（播放下半区等）静态不变。
    scrollState: LazyListState? = null,
    headerItemIndex: Int = 0,
    content: @Composable () -> Unit,
) {
    val ambient = rememberImmersiveAmbient(candidates, title)
    val reducedMotion = rememberYzReducedMotion()
    val density = LocalDensity.current
    val fadePx = with(density) { CinemaFeelRules.DETAIL_FADE_DP.dp.roundToPx() }
    val parallaxMaxPx = with(density) {
        CinemaFeelRules.BACKDROP_PARALLAX_MAX_DP.dp.toPx() }
    val brand = MaterialTheme.colorScheme.primary
    val typography = MaterialTheme.typography
    Box(modifier.clipToBounds().background(ambient)) { // 裁剪：视差上移不许画出信息区压到上方视频成白带
        if (candidates.any { it.isNotBlank() }) {
            // 头图只占顶部约六成：前景 Fit 完整显示不裁主体/片名，
            // 空边同图 Crop 模糊压暗作氛围底填满（双层同候选链），
            // 下沿溶进氛围底；视差/渐隐两层同步。
            val heroMotion = if (scrollState != null)
                Modifier.cinemaBackdropMotion(
                    scrollState, headerItemIndex,
                    fadePx = { fadePx },
                    parallaxMaxPx = { parallaxMaxPx },
                    reducedMotion = reducedMotion,
                ) else Modifier
            // DetailFallbackImage 的 Fit 双层自带模糊氛围底，此处单调用。
            DetailFallbackImage(
                candidates, null,
                Modifier.fillMaxWidth().fillMaxHeight(.62f).then(heroMotion),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit)
            // 压暗 + 取色染色：顶部轻压（保返回钮可读）、中部透出海报、
            // 下部溶进氛围色，信息区文字始终压在暗底上。
            Box(
                Modifier.fillMaxSize().background(
                    // 中下部加深压暗：选集/演职文字不压人脸（真机反馈）。
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .18f),
                        .30f to Color.Black.copy(alpha = .34f),
                        .62f to ambient.copy(alpha = .90f),
                        .85f to ambient.copy(alpha = .97f),
                        1f to ambient,
                    )))
            // 侧边暗角叠纵向溶底成多层渐变：两侧压暗、中央透亮。
            Box(Modifier.fillMaxSize().background(cinemaVignetteBrush()))
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(
                        ambient.copy(alpha = .82f), ambient))))
        }
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = brand,
                onPrimary = Color(0xFF0B0E13),
                // 容器色用不透明色阶（不用半透明白）：下方组件常
                // .copy(alpha=) 再调透明，半透明白会被抬成浅灰底。
                primaryContainer = lerp(ambient, brand, .35f),
                onPrimaryContainer = Color(0xFFF3F5F7),
                background = ambient,
                onBackground = Color(0xFFF3F5F7),
                surface = ambient,
                onSurface = Color(0xFFF3F5F7),
                surfaceVariant = lerp(ambient, Color.White, .12f),
                onSurfaceVariant = Color(0xFFA8B0BA),
                surfaceContainer = lerp(ambient, Color.White, .07f),
                surfaceContainerHigh = lerp(ambient, Color.White, .11f),
                surfaceContainerHighest = lerp(ambient, Color.White, .15f),
                outline = lerp(ambient, Color.White, .30f),
                outlineVariant = lerp(ambient, Color.White, .20f),
                inverseSurface = Color(0xFFF3F5F7),
                inverseOnSurface = Color(0xFF10141A),
            ),
            typography = typography,
        ) {
            // 背景恒暗，头图悬浮钮恒走深玻璃+浅图标，不再随图亮暗翻色。
            CompositionLocalProvider(LocalDetailHeaderOnLight provides false) {
                content()
            }
        }
    }
}

private val immersiveBadgeShape = RoundedCornerShape(dev.yingzhou.app.ui.YzRadius.badge)

/** 单枚徽章：高 24dp、圆角 6dp、描边+低透明填充，四色语义见 [HeaderBadgeKind]。 */
@Composable
private fun ImmersiveBadge(badge: HeaderBadge) {
    val brand = MaterialTheme.colorScheme.primary
    val (fg, fill, stroke) = when (badge.kind) {
        HeaderBadgeKind.NEUTRAL -> Triple(
            Color(0xFFC7CED8), Color.White.copy(alpha = .08f),
            Color.White.copy(alpha = .18f))
        HeaderBadgeKind.SILVER -> Triple(
            Color(0xFFB8C1CB), Color(0xFFB8C1CB).copy(alpha = .10f),
            Color(0xFFB8C1CB).copy(alpha = .34f))
        HeaderBadgeKind.GOLD -> Triple(
            Color(0xFFD8B978), Color(0xFFC5A477).copy(alpha = .13f),
            Color(0xFFC5A477).copy(alpha = .45f))
        HeaderBadgeKind.BRAND -> Triple(
            brand, brand.copy(alpha = .14f), brand.copy(alpha = .50f))
        // 预览定版：豆瓣实心金（深字）、规格/TMDB 深玻璃白字、状态实心蓝。
        HeaderBadgeKind.GOLD_FILLED -> Triple(
            Color(0xFF3A2A00), Color(0xFFF5C451).copy(alpha = .92f),
            Color(0xFFF5C451).copy(alpha = .92f))
        HeaderBadgeKind.GLASS -> Triple(
            Color.White, Color(0xFF0A1220).copy(alpha = .55f),
            Color.White.copy(alpha = .25f))
        HeaderBadgeKind.STATUS_BLUE -> Triple(
            Color.White, Color(0xFF2E7CF6), Color(0xFF2E7CF6))
        HeaderBadgeKind.PLATFORM_TMDB -> Triple(
            Color.White, Color(0xFF01B4E4), Color(0xFF01B4E4))
        HeaderBadgeKind.PLATFORM_DOUBAN -> Triple(
            Color.White, Color(0xFF00B51D), Color(0xFF00B51D))
        HeaderBadgeKind.PLATFORM_IMDB -> Triple(
            Color(0xFF1A1A1A), Color(0xFFF5C518), Color(0xFFF5C518))
        HeaderBadgeKind.PLATFORM_RT -> Triple(
            Color.White, Color(0xFFFA320A), Color(0xFFFA320A))
        HeaderBadgeKind.PLATFORM_META -> Triple(
            Color.White, Color(0xFF66CC33), Color(0xFF66CC33))
    }
    Box(
        Modifier.height(24.dp).clip(immersiveBadgeShape)
            .background(fill)
            .border(1.dp, stroke, immersiveBadgeShape)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 超长规格徽章限宽单向跑马灯，不撑出屏/不截断信息。
        YzMarqueeText(
            badge.label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.5.sp, lineHeight = 14.sp),
            fontWeight = if (badge.kind == HeaderBadgeKind.GOLD_FILLED ||
                badge.kind == HeaderBadgeKind.STATUS_BLUE
            ) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            modifier = Modifier.widthIn(max = 200.dp),
        )
    }
}

/**
 * 合并头部本体：标题（完整）→ 徽章行 → 副信息行 → 完整简介。
 * [heroHeightDp] > 0 时标题压在 hero 区下沿（详情页），= 0 时紧凑
 * 顶置（内联播放/播放下半区）。[overlay] 放返回等悬浮钮（hero 顶部）。
 * [actions] 放行动钮行（播放页收藏/找片源等），在简介之前。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ImmersiveTitleHeader(
    title: String,
    originalTitle: String = "",
    tagline: String = "",
    badges: List<HeaderBadge> = emptyList(),
    /** 地区/时长/语言/导演等副信息纯文本行（不徽章化），空则消失。 */
    subLine: String = "",
    nowPlaying: String = "",
    overview: String = "",
    /** 盲开遮罩身份：评分徽章与简介分别遮，互不连带。 */
    ratingBlindIdentity: String = "",
    overviewBlindIdentity: String = "",
    onOpenDetail: (() -> Unit)? = null,
    heroHeightDp: Int = 0,
    /** 选择界面口径：剧名/副信息/徽章居中（参考 App 沉浸详情）。 */
    centered: Boolean = false,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    overlay: @Composable () -> Unit = {},
    actions: (@Composable () -> Unit)? = null,
) {
    Column(Modifier.fillMaxWidth()) {
        if (heroHeightDp > 0) {
            Box(Modifier.fillMaxWidth().height(heroHeightDp.dp)) {
                overlay()
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalAlignment = if (centered)
                        Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    ImmersiveTitleText(title, originalTitle, hero = true,
                        centered = centered)
                }
            }
        } else {
            overlay()
            Column(
                Modifier.fillMaxWidth()
                    .padding(horizontal = horizontalPadding)
                    .padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = if (centered)
                    Alignment.CenterHorizontally else Alignment.Start,
            ) {
                ImmersiveTitleText(title, originalTitle, hero = false,
                    centered = centered)
            }
        }
        Column(
            Modifier.fillMaxWidth()
                .padding(horizontal = horizontalPadding)
                .padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 日期·类型等副信息过长左右滚动看完整，不省略号截断。
            if (subLine.isNotBlank()) YzMarqueeText(
                subLine,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE8ECF1),
                textAlign = if (centered)
                    androidx.compose.ui.text.style.TextAlign.Center else null,
            )
            if (badges.isNotEmpty()) FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp,
                    if (centered) Alignment.CenterHorizontally
                    else Alignment.Start),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                badges.forEach { badge ->
                    if (badge.isRating && ratingBlindIdentity.isNotBlank()) {
                        BlindVeil(BlindSection.RATING, identity = ratingBlindIdentity) {
                            ImmersiveBadge(badge)
                        }
                    } else {
                        ImmersiveBadge(badge)
                    }
                }
            }
            if (nowPlaying.isNotBlank()) Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    Modifier.size(7.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary))
                YzMarqueeText(
                    nowPlaying,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            if (tagline.isNotBlank()) YzMarqueeText(
                tagline.trim(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth(),
            )
            actions?.invoke()
            val cleanOverview = remember(overview) { plainOverview(overview) }
            if (cleanOverview.isNotBlank()) {
                // 完整简介默认全展开（哥哥定版），长简介可主动收起，
                // 不再默认 3 行截断；无简介整段消失不占位。
                var expanded by remember(cleanOverview) { mutableStateOf(false) }
                val veil: @Composable () -> Unit = {
                    Column {
                        // 简介折叠态左右滚动看完整（哥哥定版）；
                        // 点展开后全文多行静态阅读，不边滚边读长文。
                        if (expanded) Text(
                            cleanOverview.trim(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                lineHeight = 21.sp),
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = .88f),
                        ) else YzMarqueeText(
                            cleanOverview.trim(),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                lineHeight = 21.sp),
                            color = MaterialTheme.colorScheme.onSurface
                                .copy(alpha = .88f),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (ImmersiveHeaderRules
                                    .overviewCollapseVisible(cleanOverview)
                            ) TextButton(
                                onClick = { expanded = !expanded },
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            ) {
                                Text(if (expanded) "收起简介" else "展开完整简介")
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    appGlyph("expand"), contentDescription = null,
                                    Modifier.size(16.dp)
                                        .rotate(if (expanded) 180f else 0f),
                                )
                            }
                            if (onOpenDetail != null) {
                                Spacer(Modifier.weight(1f))
                                TextButton(
                                    onClick = onOpenDetail,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(
                                        appGlyph("info"), contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text("全部资料")
                                }
                            }
                        }
                    }
                }
                if (overviewBlindIdentity.isNotBlank()) {
                    BlindVeil(
                        BlindSection.OVERVIEW,
                        identity = overviewBlindIdentity,
                    ) { veil() }
                } else {
                    veil()
                }
            }
        }
    }
}

@Composable
private fun ImmersiveTitleText(title: String, originalTitle: String, hero: Boolean, centered: Boolean = false) {
    // 短剧名大字完整显示（居中口径不变）；长剧名单行左右滚动
    // 看完整，不多行撑高头图、不省略号吃掉片名。
    val titleSp = if (hero) when { title.length <= 4 -> 52; title.length <= 8 -> 44; title.length <= 14 -> 36; title.length <= 22 -> 30; else -> 26 } else 28
    val titleLineSp = if (hero) when { title.length <= 4 -> 58; title.length <= 8 -> 50; title.length <= 14 -> 42; title.length <= 22 -> 36; else -> 32 } else 34
    if (YzMarqueeRules.titleShouldMarquee(title)) {
        YzMarqueeText(
            title,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = titleSp.sp, lineHeight = titleLineSp.sp,
                letterSpacing = (-.4).sp),
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF3F5F7),
            textAlign = if (centered)
                androidx.compose.ui.text.style.TextAlign.Center else null,
            modifier = Modifier.fillMaxWidth(),
        )
    } else Text(
        title,
        fontSize = titleSp.sp,
        lineHeight = titleLineSp.sp,
        letterSpacing = (-.4).sp,
        fontWeight = FontWeight.Bold,
        color = Color(0xFFF3F5F7),
        textAlign = if (centered)
            androidx.compose.ui.text.style.TextAlign.Center else null,
    )
    if (originalTitle.isNotBlank() && originalTitle != title) YzMarqueeText(
        originalTitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = if (centered)
            androidx.compose.ui.text.style.TextAlign.Center else null,
        modifier = Modifier.fillMaxWidth(),
    )
}
