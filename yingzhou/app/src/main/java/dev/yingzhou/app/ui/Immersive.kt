package dev.yingzhou.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * 全局沉浸层（作者：无聊）：不用壁纸图片，靠主题色本身营造环境氛围。
 *
 * 三层叠加、全部画在内容之下（不遮内容、不拦截触摸）：
 * 1. 纵向主题渐变——顶部带主色相、腰部回落到页面底色、底部略压深；
 * 2. 顶部双光晕——右上主色光、左上辅色光，日间柔和、夜间更显，
 *    让大标题与卡片像浮在有光源的空间里，而不是贴在死色平面上；
 * 3. 底部暗角——向底栏方向渐深，滚动内容从 dock 后透过时不抢字，
 *    保证半透明玻璃底栏在任何页面都可读。
 *
 * 静态绘制、无动画：只在主题/尺寸变化时重绘，不耗电、不分散注意力。
 * 颜色全部取自当前主题（主色/辅色/底色），换主题、换强调色、日夜切换
 * 都自动跟随，不需要每套主题单独配图。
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
    val k = intensity.coerceIn(0f, 1.25f)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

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

        // 5) 底部暗角：向底栏渐深，dock 玻璃与标签的可读性靠它兜底。
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    .58f to Color.Transparent,
                    .86f to Color.Black.copy(alpha = (if (dark) .20f else .045f) * k),
                    1f to Color.Black.copy(alpha = (if (dark) .42f else .10f) * k),
                ),
            ),
        )

        // 6) 四边极淡收边：画面向中心聚拢，内容区更有纵深（只压背景，不压内容）。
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

/** 强调渐变：页眉强调线、选中下划线、区块锚点共用，主色→辅色横向流动。 */
fun yzAccentBrush(primary: Color, secondary: Color): Brush =
    Brush.horizontalGradient(listOf(primary, lerp(primary, secondary, .65f)))

/**
 * 选中面渐变（chip/分段/主按钮/快捷键共用）：主色横向由亮到深，
 * 选中态全 App 同一种「发光」质感，不再各页自配渐变停点。
 */
fun yzSelectedBrush(primary: Color): Brush = Brush.horizontalGradient(
    listOf(
        lerp(primary, Color.White, .10f), primary,
        lerp(primary, Color.Black, .14f),
    ),
)

/**
 * 静默玻璃面（未选中 chip/图标座/状态卡共用）：容器高档→容器档纵向渐变，
 * 半透让氛围光晕透出；alpha 固定，保证各页静默面深浅一致。
 */
fun yzQuietBrush(high: Color, container: Color): Brush = Brush.verticalGradient(
    listOf(high.copy(alpha = .80f), container.copy(alpha = .62f)),
)

/**
 * 玻璃卡面：比静默面更实（内容可读优先），顶边受光、底部回落容器色。
 * 日夜都取当前主题容器色，换主题/强调色自动跟随。
 */
fun yzCardBrush(high: Color, container: Color): Brush = Brush.verticalGradient(
    listOf(high.copy(alpha = .92f), container.copy(alpha = .88f)),
)
