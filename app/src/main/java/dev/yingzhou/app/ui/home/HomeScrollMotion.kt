package dev.yingzhou.app.ui.home

// 作者：无聊
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 主界面上下滑动动态效果（2026-12-25 哥哥录屏定稿）：
 * 不是普通列表直上直下——上滑时主视觉大图随滚动缩放/视差上移/
 * 渐隐，功能行起的分区以圆角叠层上盖大图底部，背景氛围色随
 * 轮播页交叉过渡（CarouselBackdropCrossfade），分区入场错峰
 * （categoryEnter）。
 *
 * 性能口径：滚动偏移只在 graphicsLayer 图层阶段读 LazyGridState
 * 快照，不进组合、不逐帧重组整页；缩放/位移/透明度全是图层
 * 属性。动效档位关或系统减少动画时恒 identity，静态层级不变。
 */
object HomeScrollMotionRules {

    /** 分区叠层上盖主视觉的高度：圆角顶边压住大图底部。 */
    val SHEET_OVERLAP_DP: Dp = 24.dp

    /** 叠层圆角（与分区卡片同语言）。 */
    val SHEET_CORNER_DP: Dp = 24.dp

    /**
     * 纵向滚动进度 0..1：滚过主视觉约 85% 高度即完成联动，
     * 之后大图已基本离场，不再继续变形。heroPx 未测得（0）恒 0。
     */
    fun progress(scrollPx: Int, heroPx: Int): Float {
        if (heroPx <= 0 || scrollPx <= 0) return 0f
        return (scrollPx.toFloat() / (heroPx * .85f)).coerceIn(0f, 1f)
    }

    /** 平滑曲线：起步/收尾都慢，中段跟手（参考录屏的溶接感）。 */
    fun eased(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        return p * p * (3f - 2f * p)
    }

    /** 主视觉缩放：灵动 1→.92、轻柔 1→.96，关档恒 1。 */
    fun heroScale(progress: Float, tier: CategoryMotionTier): Float {
        val p = eased(progress)
        return when (tier) {
            CategoryMotionTier.OFF -> 1f
            CategoryMotionTier.SUBTLE -> 1f - .04f * p
            CategoryMotionTier.EXPRESSIVE -> 1f - .08f * p
        }
    }

    /**
     * 主视觉渐隐：图先退、文字后淡——前 30% 进度保持全显让片名
     * 徽章简介可读，之后平滑淡到 .25，不硬消失（参考录屏：
     * 上滑时大图先模糊退场，文字层停留更久）。
     */
    fun heroAlpha(progress: Float, tier: CategoryMotionTier): Float {
        val delayed = eased((progress.coerceIn(0f, 1f) - .30f) / .70f)
        return when (tier) {
            CategoryMotionTier.OFF -> 1f
            CategoryMotionTier.SUBTLE -> 1f - .45f * delayed
            CategoryMotionTier.EXPRESSIVE -> 1f - .75f * delayed
        }
    }

    /**
     * 视差位移 px：大图比内容慢半拍（正值向下抵消一部分上滚），
     * 灵动抵消 45%、轻柔 25%，封顶主视觉高 45% 防露底。
     */
    fun heroParallaxPx(scrollPx: Int, heroPx: Int, tier: CategoryMotionTier): Float {
        if (scrollPx <= 0 || heroPx <= 0) return 0f
        val factor = when (tier) {
            CategoryMotionTier.OFF -> 0f
            CategoryMotionTier.SUBTLE -> .25f
            CategoryMotionTier.EXPRESSIVE -> .45f
        }
        return (scrollPx * factor).coerceAtMost(heroPx * .45f)
    }

    /** 是否启用纵向联动：关档或系统减少动画恒停。 */
    fun enabled(tier: CategoryMotionTier, reducedMotion: Boolean): Boolean =
        !reducedMotion && tier != CategoryMotionTier.OFF

    /**
     * 背景氛围图渐显进度（2026-12-26 哥哥真机定：下滑慢慢显示，
     * 不要一次性全显）：滚过整个主视觉高度才满格，比大图自身
     * 联动（85%）更慢一档；无大图时按 1000px 兜底行程。
     */
    fun backdropRevealProgress(scrollPx: Int, heroPx: Int): Float {
        if (scrollPx <= 0) return 0f
        val travel = if (heroPx > 0) heroPx.toFloat() else 1000f
        return (scrollPx.toFloat() / travel).coerceIn(0f, 1f)
    }

    /**
     * 背景透明度倍率：顶部只留一层淡淡氛围不抢主视觉与功能行，
     * 随下滑平滑升到原强度（不超原强度，深滑可读性不回退）；
     * 关档恒 1（静态原样，尊重关动效）。
     */
    fun backdropAlpha(progress: Float, tier: CategoryMotionTier): Float {
        val p = eased(progress)
        return when (tier) {
            CategoryMotionTier.OFF -> 1f
            CategoryMotionTier.SUBTLE -> .35f + .65f * p
            CategoryMotionTier.EXPRESSIVE -> .10f + .90f * p
        }
    }

    /** 背景缩放：顶部微放大虚化感，下滑慢慢落回 1，不跳变。 */
    fun backdropScale(progress: Float, tier: CategoryMotionTier): Float {
        val p = eased(progress)
        return when (tier) {
            CategoryMotionTier.OFF -> 1f
            CategoryMotionTier.SUBTLE -> 1.05f - .05f * p
            CategoryMotionTier.EXPRESSIVE -> 1.10f - .10f * p
        }
    }
}

/**
 * 整页背景随滚动渐显修饰：[revealProgress] 只在图层阶段读
 * （调用方从 LazyGridState 快照算），透明度/缩放/微位移全是
 * 图层属性，不逐帧重组；关动效时调用方恒传满格、静态原样。
 */
fun Modifier.homeBackdropReveal(
    revealProgress: () -> Float,
    tier: CategoryMotionTier,
): Modifier = graphicsLayer {
    val p = revealProgress()
    alpha = HomeScrollMotionRules.backdropAlpha(p, tier)
    val scale = HomeScrollMotionRules.backdropScale(p, tier)
    scaleX = scale
    scaleY = scale
    // 顶部背景略上提，下滑时慢慢落位，配合渐显有「露出」感。
    translationY = -(1f - HomeScrollMotionRules.eased(p)) * 36f
}

/**
 * 主视觉纵向滚动联动修饰：偏移在图层阶段从 [grid] 快照读
 * （首项为大图时用其滚动偏移，滚过首项即满进度），
 * [heroHeightPx] 由调用方 onSizeChanged 记录、只在图层读。
 * [heroItemIndex] 兼容大图上方有离线横幅等前置项。
 */
fun Modifier.homeHeroScrollMotion(
    grid: LazyGridState,
    heroItemIndex: Int,
    heroHeightPx: () -> Int,
    tier: CategoryMotionTier,
    reducedMotion: Boolean,
): Modifier {
    if (!HomeScrollMotionRules.enabled(tier, reducedMotion)) return this
    return graphicsLayer {
        val heroPx = heroHeightPx()
        val scrollPx = when {
            grid.firstVisibleItemIndex < heroItemIndex -> 0
            grid.firstVisibleItemIndex == heroItemIndex ->
                grid.firstVisibleItemScrollOffset
            else -> heroPx
        }
        val p = HomeScrollMotionRules.progress(scrollPx, heroPx)
        val scale = HomeScrollMotionRules.heroScale(p, tier)
        scaleX = scale
        scaleY = scale
        alpha = HomeScrollMotionRules.heroAlpha(p, tier)
        translationY = HomeScrollMotionRules.heroParallaxPx(scrollPx, heroPx, tier)
        // 以顶部为锚缩放：大图上沿不动、下沿收起，分区叠层顺势上盖。
        transformOrigin = TransformOrigin(.5f, 0f)
    }
}

/**
 * 分区叠层上盖：本项向上压住上一项（主视觉）底部 [overlap]，
 * 报告高度同步扣减不留空洞；圆角与底色由调用方画。
 * overlap 为 0 时零修饰（关动效/无大图时静态排布不变）。
 */
fun Modifier.overlapTopSheet(overlap: Dp): Modifier {
    if (overlap <= 0.dp) return this
    return layout { measurable, constraints ->
        val overlapPx = overlap.roundToPx()
        val placeable = measurable.measure(constraints)
        val height = (placeable.height - overlapPx).coerceAtLeast(0)
        layout(placeable.width, height) {
            placeable.placeRelative(0, -overlapPx)
        }
    }
}

/** 叠层上盖高度裁决：有大图且动效开才上盖，否则 0。 */
internal fun sheetOverlapDp(
    heroShown: Boolean,
    tier: CategoryMotionTier,
    reducedMotion: Boolean,
): Dp = if (heroShown && HomeScrollMotionRules.enabled(tier, reducedMotion)) {
    HomeScrollMotionRules.SHEET_OVERLAP_DP
} else {
    0.dp
}

/** 进度取整辅助（单测/日志用）：避免浮点噪声。 */
internal fun Float.rounded2(): Float = (this * 100).roundToInt() / 100f
