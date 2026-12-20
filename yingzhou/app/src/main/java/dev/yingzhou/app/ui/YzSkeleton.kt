package dev.yingzhou.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/**
 * 全 App 骨架屏共享件（学 OneFilm/AVBox 海报墙与 MisaTV 详情的同构占位思路，
 * 只学思路自研）：此前搜索页呼吸脉冲、推荐页静态渐变、详情/首页各绘一套，
 * 同一加载状态四种长相，且脉冲不尊重系统减少动画。现收敛为唯一骨架语言：
 * 船头形占位 + 斜向光带扫过（航迹光），与真卡同构不跳版；
 * 系统关动画时静止不扫（信息不靠动效承载，YzMotion 同口径）。
 * 骨架整体 clearAndSetSemantics：读屏不逐块念占位，加载文案由页面状态面承担。
 */

/** 骨架光带是否允许扫动（纯函数便于单测）：减少动画即静止。 */
internal fun yzSkeletonShimmerAllowed(reducedMotion: Boolean): Boolean = !reducedMotion

/** 光带位置纯函数：progress 0..1 映射到 -1..2 倍宽，起止都在块外不露边。 */
internal fun yzSkeletonSweep(progress: Float): Float =
    -1f + progress.coerceIn(0f, 1f) * 3f

@Composable
fun YzSkeletonBar(
    modifier: Modifier = Modifier,
    shape: Shape = YzShape.prowBadge,
) {
    val c = MaterialTheme.colorScheme
    val reduced = rememberYzReducedMotion()
    val base = Brush.linearGradient(listOf(
        c.surfaceContainerHigh.copy(alpha = .90f),
        c.surfaceVariant.copy(alpha = .55f),
        c.surfaceContainerHigh.copy(alpha = .75f)))
    Box(modifier.clip(shape).background(base)) {
        if (yzSkeletonShimmerAllowed(reduced)) {
            val transition = rememberInfiniteTransition(label = "yz-skeleton")
            val progress by transition.animateFloat(
                initialValue = 0f, targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    tween(YzMotion.long4 * 2, easing = LinearEasing),
                    RepeatMode.Restart),
                label = "yz-skeleton-sweep",
            )
            val sweep = yzSkeletonSweep(progress)
            Box(
                Modifier.matchParentSize().background(
                    Brush.linearGradient(
                        colors = listOf(
                            c.primary.copy(alpha = 0f),
                            c.primary.copy(alpha = .14f),
                            c.primary.copy(alpha = 0f),
                        ),
                        start = Offset(sweep * 400f, 0f),
                        end = Offset((sweep + 1f) * 400f, 200f),
                    ),
                ),
            )
        }
    }
}

/**
 * 海报骨架卡：与 MediaPoster 真卡同构（2:3 海报位 + 两行文字位），
 * 网格/横滑货架/搜索结果共用，加载完换真卡不跳高。
 * list=true 为横排列表形态（小海报 + 右侧三行）。
 */
@Composable
fun YzPosterSkeletonCard(modifier: Modifier = Modifier, list: Boolean = false) {
    if (list) {
        Row(
            modifier.fillMaxWidth().clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            YzSkeletonBar(
                Modifier.width(64.dp).aspectRatio(2f / 3f),
                shape = YzShape.prowPoster,
            )
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
            ) {
                YzSkeletonBar(Modifier.fillMaxWidth(.8f).height(14.dp))
                YzSkeletonBar(Modifier.fillMaxWidth(.5f).height(11.dp))
                YzSkeletonBar(Modifier.fillMaxWidth(.35f).height(11.dp))
            }
        }
    } else {
        Column(modifier.clearAndSetSemantics { }) {
            YzSkeletonBar(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f),
                shape = YzShape.prowPoster,
            )
            Spacer(Modifier.height(YzSpace.chipGap))
            YzSkeletonBar(Modifier.fillMaxWidth(.82f).height(12.dp))
            Spacer(Modifier.height(6.dp))
            YzSkeletonBar(Modifier.fillMaxWidth(.55f).height(10.dp))
        }
    }
}
