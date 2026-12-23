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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.translate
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
    val base = remember(c.surfaceContainerHigh, c.surfaceVariant) {
        Brush.linearGradient(listOf(
            c.surfaceContainerHigh.copy(alpha = .90f),
            c.surfaceVariant.copy(alpha = .55f),
            c.surfaceContainerHigh.copy(alpha = .75f)))
    }
    if (!yzSkeletonShimmerAllowed(reduced)) {
        Box(modifier.clip(shape).background(base))
        return
    }
    val transition = rememberInfiniteTransition(label = "yz-skeleton")
    // 优化17：动画值只在绘制阶段读。此前 `by` 在组合阶段读，每条骨架条
    // （海报卡 3 条、首页骨架墙 27 条）逐帧重组+新建渐变，加载期正是最卡时。
    // 光带渐变只建一次，绘制时平移画布扫过，零逐帧分配、零重组。
    val progress = transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(YzMotion.skeletonPeriod, easing = LinearEasing),
            RepeatMode.Restart),
        label = "yz-skeleton-sweep",
    )
    val sweepBrush = remember(c.primary) {
        Brush.linearGradient(
            colors = listOf(
                c.primary.copy(alpha = 0f),
                c.primary.copy(alpha = .14f),
                c.primary.copy(alpha = 0f),
            ),
            start = Offset(0f, 0f),
            end = Offset(400f, 200f),
        )
    }
    Box(modifier.clip(shape).background(base).drawWithContent {
        drawContent()
        val sweep = yzSkeletonSweep(progress.value)
        translate(left = sweep * 400f) { drawRect(sweepBrush) }
    })
}

/**
 * 海报骨架卡：与真卡同构（2:3 海报位 + 标题/元信息/简介两行文字位，优化46），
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
                Modifier.width(YzSkeletonSpec.listThumbWidth)
                    .aspectRatio(YzSkeletonSpec.posterAspect),
                shape = YzShape.prowPoster,
            )
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(YzSpace.chipGap),
            ) {
                YzSkeletonBar(Modifier.fillMaxWidth(.8f).height(YzSkeletonSpec.listTitleBarHeight))
                YzSkeletonBar(Modifier.fillMaxWidth(.5f).height(YzSkeletonSpec.listMetaBarHeight))
                YzSkeletonBar(Modifier.fillMaxWidth(.35f).height(YzSkeletonSpec.listMetaBarHeight))
            }
        }
    } else {
        Column(modifier.clearAndSetSemantics { }) {
            YzSkeletonBar(
                Modifier.fillMaxWidth().aspectRatio(YzSkeletonSpec.posterAspect),
                shape = YzShape.prowPoster,
            )
            Spacer(Modifier.height(YzSpace.chipGap))
            YzSkeletonBar(Modifier.fillMaxWidth(.82f).height(YzSkeletonSpec.titleBarHeight))
            Spacer(Modifier.height(YzSkeletonSpec.lineGap))
            YzSkeletonBar(Modifier.fillMaxWidth(.55f).height(YzSkeletonSpec.metaBarHeight))
            Spacer(Modifier.height(YzSkeletonSpec.lineGap))
            YzSkeletonBar(Modifier.fillMaxWidth(.94f).height(YzSkeletonSpec.metaBarHeight))
            Spacer(Modifier.height(YzSkeletonSpec.lineGap - 1.dp))
            YzSkeletonBar(Modifier.fillMaxWidth(YzSkeletonSpec.lastLineFraction).height(YzSkeletonSpec.metaBarHeight))
        }
    }
}

/**
 * 列表行骨架（优化55 路A）：与设置/选项行同构（图标座 + 标题/副题两行 +
 * 右端值位），行高走 YzInnerRules 同口径，加载完换真行不跳高。
 * showTrailing=false 时不画右端值位（纯导航行形态）。
 */
@Composable
fun YzListRowSkeleton(
    modifier: Modifier = Modifier,
    showSubtitle: Boolean = true,
    showTrailing: Boolean = true,
) {
    Row(
        modifier.fillMaxWidth().clearAndSetSemantics { }
            .height(YzInnerRules.rowMinHeightDp(showSubtitle).dp)
            .padding(horizontal = YzInnerSpec.rowPaddingH),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(YzSpace.rowGap),
    ) {
        YzSkeletonBar(
            Modifier.width(YzInnerSpec.rowIconSeat).height(YzInnerSpec.rowIconSeat),
            shape = YzShape.prowControl,
        )
        Column(
            Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(YzSkeletonSpec.lineGap),
        ) {
            YzSkeletonBar(Modifier.fillMaxWidth(.55f).height(YzSkeletonSpec.listTitleBarHeight))
            if (showSubtitle) YzSkeletonBar(
                Modifier.fillMaxWidth(.8f).height(YzSkeletonSpec.listMetaBarHeight))
        }
        if (showTrailing) YzSkeletonBar(
            Modifier.width(44.dp).height(YzSkeletonSpec.listMetaBarHeight))
    }
}

/**
 * 文本段落骨架（优化55 路A）：简介/正文加载占位，行数钳制 1..6，
 * 末行收窄到 lastLineFraction（真段落末行不满行）；行高走 meta 条高、
 * 行距走 lineGap，与海报卡文字位同语言。只占位不编造字数/内容。
 */
@Composable
fun YzTextLinesSkeleton(
    modifier: Modifier = Modifier,
    lines: Int = 3,
) {
    val count = lines.coerceIn(1, YzSkeletonSpec.maxTextLines)
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { },
        verticalArrangement = Arrangement.spacedBy(YzSkeletonSpec.lineGap),
    ) {
        repeat(count) { index ->
            val fraction = if (index == count - 1 && count > 1)
                YzSkeletonSpec.lastLineFraction else 1f
            YzSkeletonBar(
                Modifier.fillMaxWidth(fraction).height(YzSkeletonSpec.metaBarHeight))
        }
    }
}
