package dev.yingzhou.app.ui

import android.provider.Settings
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * 全 App 动效令牌（39 深研·设计系统批落地）。
 *
 * 此前时长散落在各页手写（70/85/150/180/220/260/300/600…），同一类动作
 * 不同页手感不一致，也无处统一调。现收敛为唯一令牌源：
 * - 时长阶梯对齐 Material Design 3 motion duration tokens
 *   （short 50/100/150/200、medium 250/300/350/400、long 450/500/550/600），
 *   小状态变化走 short、进出场走 medium、整页/大面走 long，不许再手写新数值。
 * - 缓动对齐 M3 easing tokens：入场 emphasized-decelerate、退场
 *   emphasized-accelerate、原地小变化 standard。入场慢收尾、退场快离场，
 *   与时长不对称同理（进 250~400 / 出 150~200）。
 * - 按压是唯一例外档：按下 70ms 跟手（比 short2 更快，手指落点被手指挡住，
 *   反馈慢了等于没有）、松手 150ms 回弹，数值保留既有手感只收进令牌。
 * - 系统关动画（ANIMATOR_DURATION_SCALE=0，无障碍「移除动画」/开发者选项）
 *   时按压形变等装饰动效直接停，信息不靠动效承载（Apple HIG Reduce Motion
 *   同口径）；图片交叉淡入此前已按此口径处理（YingzhouApp），现推广到按压层。
 */
object YzMotion {
    // M3 duration tokens（ms）。
    const val short1 = 50
    const val short2 = 100
    const val short3 = 150
    const val short4 = 200
    const val medium1 = 250
    const val medium2 = 300
    const val medium3 = 350
    const val medium4 = 400
    const val long1 = 450
    const val long2 = 500
    const val long3 = 550
    const val long4 = 600

    /** 按压：按下跟手 / 松手回弹（既有手感数值，见文件头）。 */
    const val pressIn = 70
    const val pressOut = short3

    /** 入场缓动：快起慢收，元素落位有「刹车感」。 */
    val enterEasing: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    /** 退场缓动：慢起快走，不拖泥带水占屏。 */
    val exitEasing: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
    /** 原地小变化（选中/展开/数值滚动）：匀称标准曲线。 */
    val standardEasing: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** 进场规格：medium 档 + 入场缓动。面板/抽屉/卡片入场统一走它。 */
    fun <T> enter(durationMs: Int = medium2): TweenSpec<T> =
        tween(durationMs, easing = enterEasing)

    /** 退场规格：比入场短一档 + 退场缓动，关得比开得快。 */
    fun <T> exit(durationMs: Int = short4): TweenSpec<T> =
        tween(durationMs, easing = exitEasing)

    /** 原地变化规格：short 档 + 标准缓动。 */
    fun <T> inPlace(durationMs: Int = short3): TweenSpec<T> =
        tween(durationMs, easing = standardEasing)

    /**
     * 选中态切换规格（分段/chip/页签/选项行共用）：short4 原地交叉，
     * 与底栏选中透镜滑动同节奏感；系统关动画时直接落位（snap），
     * 选中信息靠形状/描边/字重静态承载，不靠动效。
     */
    fun <T> selection(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap() else inPlace(short4)

    /**
     * 语义时长别名（优化55 路A）：调用方按语义选，不再自挑阶梯档。
     * 内容交叉淡入（骨架→真内容/图片）medium1；起播熄灯 long2
     * （Infuse/Netflix 影院熄灯口径：界面退后、黑场淡入，播放路消费）；
     * 骨架光带一周期 long4×2（太快显焦虑、太慢像卡死）。
     */
    const val contentCrossfade = medium1
    const val cinemaFade = long2
    const val skeletonPeriod = long4 * 2

    /**
     * Spring 双档（M3 Expressive 口径）：空间动效（位移/缩放/形状变形）
     * 允许轻微过冲有弹性，效果动效（透明度/颜色）不过冲免闪烁。
     * 阻尼/刚度为本 App 定值：空间 .75/420、效果 1.0/380。
     */
    const val spatialDamping = .75f
    const val spatialStiffness = 420f
    const val effectsDamping = 1f
    const val effectsStiffness = 380f

    /** 空间 spring：面板落位/选中透镜/形状变形；减少动效时 snap。 */
    fun <T> spatialSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = spatialDamping, stiffness = spatialStiffness)

    /** 效果 spring：透明度/颜色过渡，不过冲；减少动效时 snap。 */
    fun <T> effectsSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = effectsDamping, stiffness = effectsStiffness)

    /**
     * 列表入场 stagger 延迟（纯规则）：每项 +30ms、上限 8 项封顶
     * （第 9 项起同延迟，长列表尾部不越等越久）；减少动效归零。
     * 只给首屏入场用，滚动复用项不重播（调用方以 key/已播标记保证）。
     */
    const val staggerStepMs = 30
    const val staggerMaxItems = 8
    fun staggerDelayMs(index: Int, reducedMotion: Boolean): Int =
        if (reducedMotion) 0
        else index.coerceIn(0, staggerMaxItems) * staggerStepMs

    /**
     * 滑动动态语义令牌（2026-12-25 哥哥补充「app 滑动的动态效果」）：
     * 上下滑动联动（首页 hero 缩放/视差，HomeScrollMotion 消费）、
     * 横滑吸附（轮播 pager 天然分页吸附；功能行/货架 LazyRow 走
     * [rememberYzSnapFling]）、页面切换（YzPageEnter）、入场错峰
     * （[yzEnterStagger]）四类动作只从这里取时长/曲线，页面不许
     * 再手写数值。关动效双门：App 内动态效果档 OFF（分类显示，
     * CategoryMotionTier）与系统减少动画，任一关即停装饰动效，
     * 用户主动滑动本身永不拦。
     */
    /** 页面前进/返回/页签时长（YzPageMotionRules 引用同值）。 */
    const val pagePush = medium2
    const val pagePop = medium1
    const val pageFadeThrough = medium1
    /** 入场错峰单项时长：medium1 入场缓动，与页面入场同节奏。 */
    const val staggerItem = medium1
    /** 入场错峰起始下沉（dp）：只浮现不旅行，减少动效归零。 */
    const val staggerRiseDp = 14f
    /** 横滑吸附落位：空间 spring（轻过冲），货架/功能行共用。 */
    fun snapSpec(reducedMotion: Boolean): AnimationSpec<Float> =
        spatialSpring(reducedMotion)

    /**
     * 横滑吸附裁决（纯规则）：等宽货架/功能行吸附到项首对齐；
     * 不等宽 chip 轨不吸附（吸附会把长 chip 拽回、滑动发涩）；
     * 减少动效时吸附保留落位对齐但无过冲动画（snapFling 本体
     * 是手势落位不是装饰动画，停掉反而停在半张卡上）。
     */
    fun shelfSnapEnabled(uniformItemWidth: Boolean, itemCount: Int): Boolean =
        uniformItemWidth && itemCount > 1

    /**
     * 底栏选中透镜/图标/按压 spring（既有手感数值收进令牌）：
     * 透镜滑行 .94/520 不过冲抢眼，图标放大 .8/520，按压回弹
     * .62/640；减少动效一律 snap 落位。
     */
    fun <T> dockSelectionSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = .94f, stiffness = 520f)

    fun <T> dockGlyphSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = .8f, stiffness = 520f)

    fun <T> dockPressSpring(reducedMotion: Boolean): AnimationSpec<T> =
        if (reducedMotion) snap()
        else spring(dampingRatio = .62f, stiffness = 640f)

    /** 系统动画缩放为 0 即用户明确关动画，装饰动效停（纯函数便于单测）。 */
    fun isReducedMotion(animatorDurationScale: Float): Boolean =
        animatorDurationScale == 0f

    /** 首页轮播自动推进门：系统减少动画时停自动轮播（手滑/点指示器仍可用，
     *  用户主动操作不拦）；单张无可轮播同样不启动定时。思路学 xiugou-tv
     *  （GPL，只学思路自研）：尊重系统动效偏好而非自设开关。 */
    fun carouselAutoPlayAllowed(count: Int, reducedMotion: Boolean): Boolean =
        count > 1 && !reducedMotion
}

/** 读系统「移除动画」状态；读不到按未关处理，不误杀动效。 */
@Composable
fun rememberYzReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val scale = runCatching {
            Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        YzMotion.isReducedMotion(scale)
    }
}

/**
 * 横滑吸附统一入口：功能行/等宽货架 LazyRow 共用，吸附到项首
 * 对齐（SnapPosition.Start，与内容左内边距对位，停下时整卡
 * 露全不切半张）。轮播走 HorizontalPager 天然分页吸附，不走这里。
 * 不等宽 chip 轨不要用（见 [YzMotion.shelfSnapEnabled]）。
 */
@Composable
fun rememberYzSnapFling(state: LazyListState): FlingBehavior =
    rememberSnapFlingBehavior(
        lazyListState = state,
        snapPosition = SnapPosition.Start,
    )

/**
 * 入场错峰统一实现：挂载时按 index 延迟浮现（淡入 + 下沉回位），
 * 时长/曲线/延迟全走 [YzMotion] 令牌。只在图层阶段读动画值
 * （graphicsLayer lambda），不逐帧重组内容；减少动效或 enabled
 * =false（App 内动效档 OFF）时零包装直通。调用方以稳定 key
 * 保证只播首屏入场，滚动复用项不重播。
 */
@Composable
fun Modifier.yzEnterStagger(
    index: Int,
    enabled: Boolean = true,
): Modifier {
    val reducedMotion = rememberYzReducedMotion()
    // 钩子恒定调用（enabled/reduced 中途变化不增减组合槽位）：
    // 关动效时进度直接落 1，图层恒等变换等于零包装。
    val progress = remember { Animatable(if (enabled && !reducedMotion) 0f else 1f) }
    LaunchedEffect(enabled, reducedMotion) {
        if (!enabled || reducedMotion) {
            progress.snapTo(1f)
        } else if (progress.value < 1f) {
            delay(YzMotion.staggerDelayMs(index, reducedMotion).toLong())
            progress.animateTo(
                1f,
                tween(YzMotion.staggerItem, easing = YzMotion.enterEasing),
            )
        }
    }
    val risePx = with(LocalDensity.current) { YzMotion.staggerRiseDp.dp.toPx() }
    return this.graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * risePx
    }
}
