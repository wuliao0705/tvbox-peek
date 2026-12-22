package dev.yingzhou.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 页面转场（39 深研·交互动效批）。
 *
 * 此前根页签与子页路由全是瞬时 if-else 硬切：点卡进详情、返回、切底栏
 * 都没有空间关系，用户只能靠内容突变判断「进了一层还是退了一层」。
 * 成熟 App 的口径（Material Design 3 motion patterns / Apple HIG）：
 * - 前进/后退（层级导航）走 shared-axis X：新页沿前进方向滑入+淡入，
 *   返回时方向反转，空间关系一眼可读；滑距只取 30dp（M3 shared axis
 *   量级），不做整屏横移——整屏滑在低端机上整页重绘且显得慢。
 * - 顶层页签（无层级关系）走 fade-through：不滑行，只淡入+极轻缩放
 *   （.98→1），不谎称页签之间有左右空间关系。
 * - 系统关动画（移除动画）时滑行/缩放全部去掉，只留 100ms 短淡入：
 *   HIG 口径是「用溶解替代滑行/缩放」，不是硬切——变化信号保留、
 *   位移去掉，前庭敏感用户不被整屏旅行晃到。
 *
 * 实现取舍（低风险优先）：
 * - 只做入场、不保留旧页做退场：旧页若保活做双页转场，播放器/短剧/
 *   阅读多实例常驻且 ViewModel 生命周期要重构，风险与收益不成比例；
 *   入场方向已足够表达层级（与 Android 系统预测返回前的单页入场同理）。
 * - 视频面（播放页/短剧/直播）不套转场：SurfaceView 参与 graphicsLayer
 *   变换有黑闪与起播延迟风险，起播速度优先于转场，调用方排除。
 * - 冷启动首屏不播（enabled=false）：启动感知优先，转场只服务导航动作。
 * - 整页只加一层 graphicsLayer（alpha/translation/scale 均为合成器
 *   属性，不触发重排与重绘内容），250~300ms 后落位即静止。
 */
enum class YzNavMotion { PUSH, POP, FADE_THROUGH }

object YzPageMotionRules {
    /** shared-axis 滑距（dp）：M3 量级，够读方向、不整屏旅行。 */
    const val slideDp = 30f

    /** fade-through 起始缩放：.98 只是「浮现」暗示，不是 zoom。 */
    const val fadeThroughStartScale = .98f

    fun durationMs(motion: YzNavMotion, reducedMotion: Boolean): Int = when {
        // 减少动效：只留短淡入（short2），不拖长等待。
        reducedMotion -> YzMotion.short2
        // 前进 medium2（M3 shared-axis 档）；返回与页签短一档，
        // 回到熟悉页面要更快落位、不抢注意力。
        motion == YzNavMotion.PUSH -> YzMotion.medium2
        else -> YzMotion.medium1
    }

    /** 起始横移（dp）：前进从右来、返回从左来、页签不滑；减少动效不滑。 */
    fun startOffsetDp(motion: YzNavMotion, reducedMotion: Boolean): Float = when {
        reducedMotion -> 0f
        motion == YzNavMotion.PUSH -> slideDp
        motion == YzNavMotion.POP -> -slideDp
        else -> 0f
    }

    fun startScale(motion: YzNavMotion, reducedMotion: Boolean): Float =
        if (!reducedMotion && motion == YzNavMotion.FADE_THROUGH)
            fadeThroughStartScale else 1f

    /**
     * 入场起始不透明度（优化09）：旧页入场时已卸载、页面底又是透明
     * Surface，alpha 从 0 起会整页半透明透出底图，与录屏帧混合成
     * 「重影叠加」。起始抬到 .55 保留淡入信号，不再透底叠字。
     */
    const val startAlpha = .55f

    fun alphaAt(progress: Float): Float =
        startAlpha + (1f - startAlpha) * progress.coerceIn(0f, 1f)
}

/**
 * 入场包装：挂载时播一次。调用方以 key(路由/页签) 保证新页是新组合，
 * 返回旧页时旧页重新挂载、按 POP 方向入场。enabled=false（冷启动
 * 首屏/播放页）零包装直通、不加 graphicsLayer 层；enabled 须在挂载
 * 期内稳定（导航动作与页面卸载同批发生，天然满足）。
 */
@Composable
fun YzPageEnter(
    motion: YzNavMotion,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val reducedMotion = rememberYzReducedMotion()
    val progress = remember { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (enabled) {
            progress.animateTo(
                1f,
                tween(
                    YzPageMotionRules.durationMs(motion, reducedMotion),
                    easing = YzMotion.enterEasing,
                ),
            )
        }
    }
    if (!enabled) { content(); return }
    val density = LocalDensity.current
    val offsetPx = with(density) {
        YzPageMotionRules.startOffsetDp(motion, reducedMotion).dp.toPx()
    }
    val startScale = YzPageMotionRules.startScale(motion, reducedMotion)
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val p = progress.value
            alpha = YzPageMotionRules.alphaAt(p)
            translationX = (1f - p) * offsetPx
            val scale = startScale + (1f - startScale) * p
            scaleX = scale
            scaleY = scale
        },
    ) { content() }
}
