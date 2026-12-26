package dev.yingzhou.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.yingzhou.app.ui.appearance.LocalPanelAlpha
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// 作者：无聊
/**
 * 液态玻璃高级感统一层（哥哥 2026-12-26：各界面/功能点击后不好看，
 * 背景颜色、没边框、边距过远、按钮设计元素过低、排版不行、没高级感，
 * 倍速尤其难看）。
 *
 * 做法不是一块实色平涂：四层叠出玻璃——
 * 1. 基底纵向渐变（容器高档→低档→背景，近不透明保滚动性能与可读）；
 * 2. 左上斜向受光 sheen（白→透明）；
 * 3. 底缘主色微光回升（暖金从下缘透上来）；
 * 4. 渐变高光描边（顶缘白高光→侧缘发丝→底缘主色）+ 主色低透明色影。
 * 选中态是玻璃金（亮金→主色→深金多停点 + sheen），不再实心金平涂；
 * 未选中是静默玻璃（受光顶面→容器面）。全 App 面板/卡/按钮/chip 共用，
 * 日夜/换肤只从 colorScheme 取，不写死颜色。
 */
object YzGlassSpec {
    /** 面板内边距（原 16 过远收近）。 */
    val panelPadding = 12.dp
    /** 面板内区块间距。 */
    val sectionGap = 8.dp
    /** chip/分段档间距（倍速网格等）。 */
    val chipGap = 6.dp
    /** 玻璃描边宽。 */
    val edgeWidth = 1.dp
}

/** 玻璃金选中面：亮金受光→主色→深金收尾，带透明度梯度透出底光。 */
fun yzLiquidGoldBrush(colors: ColorScheme, panelAlpha: Float = 1f): Brush {
    // 选中金面保底 .55，与 yzSelectedBrush 同口径防字看不见。
    val a = (panelAlpha + .10f).coerceIn(.55f, 1f)
    return Brush.linearGradient(
        listOf(
            lerp(colors.primary, Color.White, .38f).copy(alpha = .96f * a),
            colors.primary.copy(alpha = .92f * a),
            lerp(colors.primary, colors.tertiary, .35f).copy(alpha = .90f * a),
            lerp(colors.primary, Color.Black, .14f).copy(alpha = .94f * a),
        ),
    )
}

/** 静默玻璃面：顶面受光提亮→容器面→低档回落。 */
fun yzLiquidQuietBrush(colors: ColorScheme, panelAlpha: Float = 1f): Brush =
    Brush.verticalGradient(
        listOf(
            lerp(colors.surfaceContainerHigh, Color.White, .10f).copy(alpha = .96f * panelAlpha),
            colors.surfaceContainerHigh.copy(alpha = .94f * panelAlpha),
            colors.surfaceContainer.copy(alpha = .96f * panelAlpha),
            colors.surfaceContainerLow.copy(alpha = .98f * panelAlpha),
        ),
    )

/** 面板基底：主题面三段渐变 + 主色微染，近不透明（随主题走，不写死深蓝）。 */
fun yzLiquidPanelBrush(colors: ColorScheme, panelAlpha: Float = 1f): Brush =
    Brush.verticalGradient(
        listOf(
            lerp(colors.surfaceContainerHigh, colors.primary, .07f).copy(alpha = .97f * panelAlpha),
            colors.surfaceContainer.copy(alpha = .97f * panelAlpha),
            colors.surfaceContainerLow.copy(alpha = .98f * panelAlpha),
            colors.background.copy(alpha = .99f * panelAlpha),
        ),
    )

/** 左上斜向受光层。 */
fun yzLiquidSheenBrush(strong: Boolean = false): Brush {
    // 高光层随区块清晰度缩放：区块调透时不留一层奶白雾遮壁纸。
    val a = dev.yingzhou.app.ui.appearance.BlockAlphaState.floatValue
    return Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = (if (strong) .20f else .13f) * a),
            Color.White.copy(alpha = .04f * a),
            Color.Transparent,
        ),
    )
}

/** 底缘主色微光层。 */
fun yzLiquidGlowBrush(colors: ColorScheme): Brush {
    val a = dev.yingzhou.app.ui.appearance.BlockAlphaState.floatValue
    return Brush.verticalGradient(
        listOf(
            Color.Transparent,
            colors.primary.copy(alpha = .05f * a),
            colors.primary.copy(alpha = .12f * a),
        ),
    )
}

/** 渐变高光描边：顶缘白→侧缘主色发丝→底缘主色。 */
fun yzLiquidEdgeBrush(colors: ColorScheme, selected: Boolean = false): Brush {
    // 日间白高光落在白卡上等于没描边：顶缘改主色发丝、侧缘用 outline。
    val light = colors.background.luminance() >= .5f
    return Brush.verticalGradient(
        listOf(
            (if (light) colors.primary else Color.White)
                .copy(alpha = if (selected) .65f else if (light) .38f else .42f),
            colors.primary.copy(alpha = if (selected) .75f else .34f),
            (if (light) colors.outline else colors.outlineVariant)
                .copy(alpha = if (light) .55f else .45f),
            colors.primary.copy(alpha = if (selected) .55f else .26f),
        ),
    )
}

/**
 * 液态玻璃件（卡/按钮/chip/分段/状态舱共用）：
 * 色影 + 基底 + sheen + 底光 + 高光描边，一次套齐设计元素。
 */
@Composable
fun Modifier.yzLiquidGlass(
    colors: ColorScheme,
    shape: Shape,
    selected: Boolean = false,
    elevation: Dp = if (selected) 7.dp else 3.dp,
): Modifier {
    // 有壁纸时玻璃面按 LocalPanelAlpha 透出壁纸，不再近不透明白/黑 slab
    // 把壁纸只剩边距；无壁纸/禁区 alpha=1 与原来一致。
    val panelAlpha = LocalPanelAlpha.current
    return this
    .shadow(
        elevation, shape, clip = false,
        ambientColor = colors.primary.copy(alpha = if (selected) .38f else .16f),
        spotColor = colors.primary.copy(alpha = if (selected) .32f else .12f),
    )
    .clip(shape)
    .background(if (selected) yzLiquidGoldBrush(colors, panelAlpha)
        else yzLiquidQuietBrush(colors, panelAlpha))
    .background(yzLiquidSheenBrush(strong = selected))
    .background(yzLiquidGlowBrush(colors))
    .border(YzGlassSpec.edgeWidth, yzLiquidEdgeBrush(colors, selected), shape)
}

/** 液态玻璃面板面（功能面板/各子面板/选集抽屉共用外壳）。 */
@Composable
fun Modifier.yzLiquidGlassPanel(colors: ColorScheme, shape: Shape): Modifier {
    val panelAlpha = LocalPanelAlpha.current
    return this
    .shadow(
        18.dp, shape, clip = false,
        ambientColor = colors.primary.copy(alpha = .22f),
        spotColor = Color.Black.copy(alpha = .45f),
    )
    .clip(shape)
    .background(yzLiquidPanelBrush(colors, panelAlpha))
    .background(yzLiquidSheenBrush(strong = true))
    .background(yzLiquidGlowBrush(colors))
    .border(YzGlassSpec.edgeWidth, yzLiquidEdgeBrush(colors), shape)
}

/**
 * 整页液态玻璃氛围底（哥哥 2026-12-26：配置管理整页液态玻璃效果）：
 * 只叠半透明光晕不铺实色——左上主色径向光、右下辅色径向光、斜向
 * 受光、底缘主色微光。壁纸/主题底从光晕间透出，玻璃卡浮在光上，
 * 不遮壁纸、不改页面结构；滚动时光晕静止，卡片滑过光面。
 */
fun Modifier.yzLiquidGlassBackdrop(colors: ColorScheme): Modifier =
    this.drawBehind {
        drawRect(
            Brush.radialGradient(
                listOf(colors.primary.copy(alpha = .16f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(0f, 0f),
                radius = size.maxDimension * .75f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(colors.tertiary.copy(alpha = .10f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(size.width, size.height),
                radius = size.maxDimension * .8f,
            ),
        )
        drawRect(yzLiquidSheenBrush())
        drawRect(yzLiquidGlowBrush(colors))
    }
