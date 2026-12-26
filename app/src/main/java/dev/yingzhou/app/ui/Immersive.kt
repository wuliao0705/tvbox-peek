package dev.yingzhou.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.yingzhou.app.ui.appearance.BlockAlphaState

/**
 * 全局沉浸层（作者：无聊）：不用壁纸图片，靠主题色本身营造环境氛围。
 *
 * 四层叠加、全部画在内容之下（不遮内容、不拦截触摸）：
 * 1. 纵向主题渐变——顶部带主色相、腰部回落到页面底色、底部略压深；
 * 2. 顶部双光晕——右上主色光、左上辅色光，日间柔和、夜间更显，
 *    让大标题与卡片像浮在有光源的空间里，而不是贴在死色平面上；
 * 3. 夜航水痕——斜向航迹光带 + 平行水痕线从右上向左下拖尾，
 *    与船头形状的前进方向同向，是背景层的签名纹理；alpha 压在
 *    YzAlpha.wake* 内，克制不抢字，日间更淡、夜间略显；
 * 4. 底部暗角——向底栏方向渐深，滚动内容从 dock 后透过时不抢字，
 *    保证半透明玻璃底栏在任何页面都可读。
 *
 * 静态绘制、无动画：只在主题/尺寸变化时重绘，不耗电、不分散注意力。
 * 颜色全部取自当前主题（主色/辅色/底色），换主题、换强调色、日夜切换
 * 都自动跟随，不需要每套主题单独配图。
 *
 * 性能（2026-12-23 卡顿审计 P0-2）：7 组全屏渐变此前是 Canvas 直绘，
 * 内容滚动时每帧都要在半透明卡下重合成整栈。现预渲染成一张位图
 * （主题色/尺寸/intensity 变时才重绘一次），滚动帧只贴一张图；
 * 绘制内容与旧版逐项一致，观感不变。位图为全屏尺寸一份
 * （约 10MB 量级），根表面只挂一份，不逐页复制。
 */
@Composable
fun YzImmersiveBackdrop(
    base: Color,
    glow: Color,
    secondaryGlow: Color,
    dark: Boolean,
    modifier: Modifier = Modifier,
    intensity: Float = 1f,
) {
    val density = LocalDensity.current
    var sizePx by remember { mutableStateOf(IntSize.Zero) }
    val bitmap = remember(base, glow, secondaryGlow, dark, intensity, sizePx, density) {
        if (sizePx.width <= 0 || sizePx.height <= 0) null else {
            // 优化56 路C：渐变氛围底降采样预渲染（长边封顶 1280，见
            // BackdropScaleRules），贴图时放大铺满；dp 密度同乘缩放比，
            // 水痕线宽/光带版式比例不变。像素量约降到全屏原图的 1/3.5。
            val (rw, rh) = BackdropScaleRules.renderSize(sizePx.width, sizePx.height)
            val scale = BackdropScaleRules.scaleOf(sizePx.width, sizePx.height)
            val bmp = ImageBitmap(rw, rh)
            CanvasDrawScope().draw(
                androidx.compose.ui.unit.Density(
                    density.density * scale, density.fontScale),
                LayoutDirection.Ltr, Canvas(bmp),
                Size(rw.toFloat(), rh.toFloat()),
            ) {
                drawYzBackdrop(base, glow, secondaryGlow, dark, intensity)
            }
            bmp
        }
    }
    Box(
        modifier
            .onSizeChanged { sizePx = it }
            .drawBehind {
                bitmap?.let {
                    drawImage(it, dstSize = IntSize(
                        size.width.toInt().coerceAtLeast(1),
                        size.height.toInt().coerceAtLeast(1)))
                }
            },
    )
}

/** 氛围底实际绘制（预渲染到位图时调用，勿直接挂进滚动内容树）。 */
private fun DrawScope.drawYzBackdrop(
    base: Color,
    glow: Color,
    secondaryGlow: Color,
    dark: Boolean,
    intensity: Float,
) {
    val k = intensity.coerceIn(0f, 1.25f)
    run {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return

        // 1) 纵向主题渐变：顶带色、腰回底、底压深。
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to lerp(base, glow, if (dark) .17f else .11f),
                    .34f to base,
                    .72f to lerp(base, secondaryGlow, if (dark) .06f else .045f),
                    1f to lerp(base, Color.Black, if (dark) .34f else .07f),
                ),
            ),
        )

        // 2) 右上主光晕：光源感的主要来源，中心压到屏外上方，只留柔边进画面。
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    glow.copy(alpha = (if (dark) .34f else .20f) * k),
                    glow.copy(alpha = (if (dark) .12f else .07f) * k),
                    Color.Transparent,
                ),
                center = Offset(w * .84f, -h * .06f),
                radius = w.coerceAtLeast(h * .55f) * 1.02f,
            ),
        )

        // 3) 左上辅光晕：与主光对角呼应，避免单侧发光的廉价感。
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    secondaryGlow.copy(alpha = (if (dark) .20f else .13f) * k),
                    Color.Transparent,
                ),
                center = Offset(w * .02f, h * .16f),
                radius = w.coerceAtLeast(h * .5f) * .78f,
            ),
        )

        // 4) 顶部天光：一层极淡的白色天幕，日间提亮页眉区、夜间只留微光。
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White.copy(alpha = (if (dark) .055f else .30f) * k),
                    .30f to Color.Transparent,
                ),
            ),
        )

        // 5) 夜航水痕：航迹光带（宽而淡）+ 平行水痕线（细而疏）。
        // 方向恒右上→左下拖尾，与船头 prow 的前进方向（向右）互为因果：
        // 船向右行、水痕向左下散。只占上 2/3，底部留给暗角与 dock。
        val wakeA = (if (dark) YzAlpha.wakeDark else YzAlpha.wakeLight) * k
        val bandA = (if (dark) YzAlpha.wakeBandDark else YzAlpha.wakeBandLight) * k
        // 两条航迹光带：主带穿过页头后方，副带在腰部呼应。
        listOf(
            Triple(.96f, .02f, 30f),
            Triple(.78f, .34f, 20f),
        ).forEach { (sx, sy, bandDp) ->
            val start = Offset(w * sx, h * sy)
            val end = Offset(w * (sx - .72f), h * (sy + .52f))
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        glow.copy(alpha = bandA),
                        secondaryGlow.copy(alpha = bandA * .7f),
                        Color.Transparent,
                    ),
                    start = start, end = end,
                ),
                start = start, end = end,
                strokeWidth = bandDp.dp.toPx(), cap = StrokeCap.Round,
            )
        }
        // 平行水痕线：间距不等（疏密有致），每条尾端渐隐不切断。
        listOf(.08f, .20f, .34f, .50f, .68f).forEachIndexed { i, t ->
            val start = Offset(w * (1.02f - t * .28f), h * (t * .62f - .04f))
            val end = Offset(start.x - w * .58f, start.y + h * .42f)
            val lineColor = if (i % 2 == 0) glow else secondaryGlow
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(
                        lineColor.copy(alpha = wakeA * (1f - i * .12f)),
                        lineColor.copy(alpha = wakeA * .45f),
                        Color.Transparent,
                    ),
                    start = start, end = end,
                ),
                start = start, end = end,
                strokeWidth = (if (i == 1) 1.6f else 1.1f).dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        // 船头侧短浪花刻度：右上三道短斜线，像船头切开水面的刻痕。
        repeat(3) { i ->
            val start = Offset(w * (.86f - i * .07f), h * (.10f + i * .045f))
            drawLine(
                color = Color.White.copy(alpha = wakeA * 1.15f),
                start = start,
                end = Offset(start.x - w * .09f, start.y + h * .065f),
                strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round,
            )
        }

        // 6) 底部暗角：向底栏渐深，dock 玻璃与标签的可读性靠它兜底。
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    .58f to Color.Transparent,
                    .86f to Color.Black.copy(alpha = (if (dark) .20f else .045f) * k),
                    1f to Color.Black.copy(alpha = (if (dark) .42f else .10f) * k),
                ),
            ),
        )

        // 7) 四边极淡收边：画面向中心聚拢，内容区更有纵深（只压背景，不压内容）。
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Black.copy(alpha = (if (dark) .14f else .035f) * k),
                ),
                center = Offset(w * .5f, h * .42f),
                radius = maxOf(w, h) * .78f,
            ),
        )
    }
}

/**
 * 玻璃面渐变（底栏/浮层共用）：顶边受光、腰部透出底色、底部带一点主色反光。
 * alpha 由调用方按样式给：越通透越要靠底部暗角与描边兜可读性。
 */
fun yzGlassBrush(base: Color, primary: Color, dark: Boolean, alpha: Float): Brush {
    val a = alpha.coerceIn(0f, 1f)
    return Brush.verticalGradient(
        colorStops = arrayOf(
            0f to lerp(base, Color.White, if (dark) .16f else .55f)
                .copy(alpha = (a + .10f).coerceAtMost(1f)),
            .38f to base.copy(alpha = a),
            1f to lerp(base, primary, if (dark) .13f else .09f)
                .copy(alpha = (a + .05f).coerceAtMost(1f)),
        ),
    )
}

/**
 * 强调渐变：页眉强调线、选中下划线、区块锚点共用。
 * 主色起笔→辅色→半透拖尾，水痕式收尾，不再两端等实的通用渐变。
 */
fun yzAccentBrush(primary: Color, secondary: Color): Brush =
    Brush.horizontalGradient(
        listOf(primary, lerp(primary, secondary, .65f),
            secondary.copy(alpha = .45f)))

/**
 * 选中面渐变（chip/分段/主按钮/快捷键共用）：主色横向由亮到深，
 * 选中态全 App 同一种「发光」质感，不再各页自配渐变停点。
 */
fun yzSelectedBrush(primary: Color): Brush {
    // 选中面跟随区块清晰度，但保底 .55 防白字落在壁纸上看不见。
    val a = BlockAlphaState.floatValue.coerceIn(.55f, 1f)
    return Brush.linearGradient(
        listOf(
            lerp(primary, Color.White, .38f).copy(alpha = .96f * a),
            primary.copy(alpha = .92f * a),
            lerp(primary, Color.Black, .08f).copy(alpha = .90f * a),
            lerp(primary, Color.Black, .18f).copy(alpha = .94f * a),
        ),
    )
}

/**
 * 静默玻璃面（未选中 chip/图标座/状态卡共用）：容器高档→容器档纵向渐变。
 * 2026-12-23 卡顿审计 P0-2：alpha 提到 1.0 实色——半透面让氛围底
 * 无法被遮挡剔除，滚动时底+卡+内容全层合成；观感靠渐变本身与描边，
 * 不再靠透出光晕（浮层/dock 的 yzGlassBrush 仍保留半透）。
 */
fun yzQuietBrush(high: Color, container: Color): Brush {
    // 区块清晰度：全 App 静默玻璃面统一乘用户不透明度，透出壁纸。
    val a = BlockAlphaState.floatValue
    return Brush.verticalGradient(
        listOf(
            lerp(high, Color.White, .10f).copy(alpha = .96f * a),
            high.copy(alpha = .94f * a),
            container.copy(alpha = .97f * a),
        ),
    )
}

/**
 * 玻璃卡面：顶边受光、底部回落容器色，实色（alpha=1，理由同上）。
 * 日夜都取当前主题容器色，换主题/强调色自动跟随。
 */
fun yzCardBrush(high: Color, container: Color): Brush {
    val a = BlockAlphaState.floatValue
    return Brush.verticalGradient(
        listOf(
            lerp(high, Color.White, .08f).copy(alpha = .97f * a),
            high.copy(alpha = .95f * a),
            container.copy(alpha = .98f * a),
        ),
    )
}
