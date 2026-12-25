package dev.yingzhou.app.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode

/**
 * 电影氛围感觉对齐（2026-12-25 哥哥补充「达成那个 app 的感觉，
 * 就是我发你的视频的那个感觉」）：大图溶背景多层渐变、上下滑动
 * 动态（大图缩放视差渐隐、分区叠层）、分区层次横滑、详情精致、
 * 深黑深蓝暖金点缀、紧凑无大留白。
 *
 * 首页纵向联动已有 HomeScrollMotion；本文件补其余页共用的纯规则：
 * 详情全屏海报背景上滑联动（此前背景静止贴在 LazyColumn 之下，
 * 内容滑走背景纹丝不动，是「不像视频」的主因）、大图侧边暗角
 * （此前只有纵向渐变一层，画面两侧发飘）、紧凑分区距。
 * 滚动偏移只在 graphicsLayer 图层阶段读快照，不进组合；
 * 系统减少动画时恒 identity，静态层级不变。
 */
object CinemaFeelRules {

    /** 详情背景联动完成距离（dp）：滑过约一个头图高即溶入氛围底。 */
    const val DETAIL_FADE_DP = 420f

    /** 背景起始微放大：给视差位移留边，上滑回收到 1 不露底。 */
    const val BACKDROP_SCALE_FROM = 1.08f
    const val BACKDROP_SCALE_TO = 1f

    /** 背景渐隐下限：溶到氛围色上仍留一层片目气息，不全黑。 */
    const val BACKDROP_ALPHA_MIN = .45f

    /** 背景视差系数：背景比内容慢，上滑只跟走 18%。 */
    const val BACKDROP_PARALLAX_FACTOR = .18f

    /** 背景视差封顶（dp）：放大余量内，防露边。 */
    const val BACKDROP_PARALLAX_MAX_DP = 64f

    /** 背景模糊上限 px：上滑溶接时背景由清到糊，与缩放/渐隐同步。 */
    const val BACKDROP_BLUR_MAX_PX = 28f

    /** 背景模糊半径：0→[BACKDROP_BLUR_MAX_PX]，进度线性。 */
    fun backdropBlurPx(progress: Float): Float =
        BACKDROP_BLUR_MAX_PX * progress.coerceIn(0f, 1f)

    /** 头图标题渐隐下限：滑离时先淡，不与下方分区硬叠字。 */
    const val HEADER_ALPHA_MIN = .15f

    /** 大图侧边暗角强度：两侧压暗、中央透亮，视线收向标题区。 */
    const val VIGNETTE_SIDE_ALPHA = .38f

    /** 紧凑分区距（dp）：视频感分区贴得紧，替代 22dp 大留白。 */
    const val SECTION_GAP_DP = 14f

    /** 详情分区题上距（dp）：紧凑口径，替代 sectionGap-2=20。 */
    const val DETAIL_SECTION_TOP_DP = 14f

    /** 纵向滚动进度 0..1；fadePx 未测得（≤0）恒 0。 */
    fun progress(scrollPx: Int, fadePx: Int): Float {
        if (fadePx <= 0 || scrollPx <= 0) return 0f
        return (scrollPx.toFloat() / fadePx).coerceIn(0f, 1f)
    }

    /** 背景缩放：1.08→1，上滑时大图轻轻收回。 */
    fun backdropScale(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return BACKDROP_SCALE_FROM + (BACKDROP_SCALE_TO - BACKDROP_SCALE_FROM) * p
    }

    /** 背景透明度：1→[BACKDROP_ALPHA_MIN]，溶进取色氛围底。 */
    fun backdropAlpha(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return 1f - (1f - BACKDROP_ALPHA_MIN) * p
    }

    /** 背景视差位移 px（负值上移）：跟走 18%、封顶防露边。 */
    fun backdropParallaxPx(scrollPx: Int, maxPx: Float): Float {
        if (scrollPx <= 0 || maxPx <= 0f) return 0f
        return -(scrollPx * BACKDROP_PARALLAX_FACTOR).coerceAtMost(maxPx)
    }

    /** 头图内容透明度：1→[HEADER_ALPHA_MIN]。 */
    fun headerAlpha(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return 1f - (1f - HEADER_ALPHA_MIN) * p
    }

    /** 是否启用滚动联动：系统减少动画恒停。 */
    fun enabled(reducedMotion: Boolean): Boolean = !reducedMotion

    /**
     * 列表滚动量 px：首项为头图时用其偏移，滚过头图即满程；
     * 头图上方有离线横幅等前置项时以 [headerItemIndex] 对位，
     * 未滚到头图恒 0，不提前变形。
     */
    fun scrollPx(firstVisibleIndex: Int, firstVisibleOffsetPx: Int,
        headerItemIndex: Int, fadePx: Int): Int = when {
        firstVisibleIndex < headerItemIndex -> 0
        firstVisibleIndex == headerItemIndex -> firstVisibleOffsetPx.coerceAtLeast(0)
        else -> fadePx.coerceAtLeast(0)
    }
}

/**
 * 大图侧边暗角：横向多层渐变（两侧压暗→中央透明），与既有
 * 纵向溶底渐变叠加成多层；首页大图/详情背景共用同一强度。
 */
fun cinemaVignetteBrush(): Brush = Brush.horizontalGradient(
    0f to Color.Black.copy(alpha = CinemaFeelRules.VIGNETTE_SIDE_ALPHA),
    .22f to Color.Transparent,
    .78f to Color.Transparent,
    1f to Color.Black.copy(alpha = CinemaFeelRules.VIGNETTE_SIDE_ALPHA),
)

/**
 * 详情全屏背景上滑联动：缩放回收 + 视差上移 + 渐隐溶入氛围底。
 * [fadePx]/[parallaxMaxPx] 由调用方按密度换算后以 lambda 传入，
 * 只在图层阶段读；减少动画时零修饰。
 */
fun Modifier.cinemaBackdropMotion(
    list: LazyListState,
    headerItemIndex: Int,
    fadePx: () -> Int,
    parallaxMaxPx: () -> Float,
    reducedMotion: Boolean,
): Modifier {
    if (!CinemaFeelRules.enabled(reducedMotion)) return this
    return graphicsLayer {
        val fade = fadePx()
        val scroll = CinemaFeelRules.scrollPx(
            list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset,
            headerItemIndex, fade)
        val p = CinemaFeelRules.progress(scroll, fade)
        val scale = CinemaFeelRules.backdropScale(p)
        scaleX = scale
        scaleY = scale
        alpha = CinemaFeelRules.backdropAlpha(p)
        translationY = CinemaFeelRules.backdropParallaxPx(scroll, parallaxMaxPx())
        // 模糊溶接：上滑背景渐糊溶入氛围底（API31+ RenderEffect，
        // 低版本只有缩放/视差/渐隐，不硬凑）。
        val blur = CinemaFeelRules.backdropBlurPx(p)
        renderEffect = if (blur > .5f &&
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S)
            BlurEffect(blur, blur, TileMode.Clamp) else null
        transformOrigin = TransformOrigin(.5f, 0f)
    }
}

/** 头图内容上滑渐隐（标题/徽章/简介随滑离先淡，不硬叠下方分区）。 */
fun Modifier.cinemaHeaderMotion(
    list: LazyListState,
    headerItemIndex: Int,
    fadePx: () -> Int,
    reducedMotion: Boolean,
): Modifier {
    if (!CinemaFeelRules.enabled(reducedMotion)) return this
    return graphicsLayer {
        val fade = fadePx()
        val scroll = CinemaFeelRules.scrollPx(
            list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset,
            headerItemIndex, fade)
        alpha = CinemaFeelRules.headerAlpha(
            CinemaFeelRules.progress(scroll, fade))
    }
}
