package dev.yingzhou.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil

/**
 * 全区块 chrome 统一规格（优化16，用户反馈阅读/导入源/直播/听歌导航栏与
 * 功能键样式大小位置与主界面对不上）。
 *
 * 底栏：主界面/音乐/导入源/旧阅读共用 GlassBottomBar 同一组件；阅读本体是
 * Archive 独立 Activity，其底栏按本规格对齐（archive dimens 同值：高 62、
 * 图标 22、悬浮底距 12、标签 11sp、居中簇宽与阅读 dock 同公式 243.44dp、
 * 选中透镜高 52）。
 * 优化36 区块口径（键数 4–5、返回主页恒末位、插件页签宿主清洗、根栏
 * 插件附加项封顶）见 ZoneDockRules；键数不同只影响簇宽，高度/图标/
 * 标签/悬浮距恒同。
 *
 * 功能键位置规则（全页肌肉记忆）：返回左上；右侧动作低频→高频向右递增，
 * 搜索恒最右、刷新次右、添加/布局/音源等靠内；座 48dp 触摸目标、图标 22dp、
 * 键间距 8dp，一律走 YzIconButton/MediaAction，不自绘方块键。
 */
object YzChromeSpec {
    /** dock 高度（字号放大时 navigationHeight 在此基础上加）。 */
    const val dockHeightDp = 62
    /** dock 距导航栏上沿的悬浮距。 */
    const val dockLiftDp = 12
    /** dock 两侧最小留边（簇居中，宽屏两侧对称内收）。 */
    const val dockSideDp = 12
    /** dock 图标尺寸，与 YzIcon.standard 同值。 */
    const val dockIconDp = 22
    /** dock 标签字号（labelSmall）。 */
    const val dockLabelSp = 11
    /** dock 内边距（选中透镜上下各让此值，透镜高 = 62-2*5 = 52）。 */
    const val dockInsetDp = 5
    /** 页头功能键触摸座 / 图标 / 键间距。 */
    const val actionSeatDp = 48
    const val actionIconDp = 22
    const val actionGapDp = 8
}

internal const val NavLift = YzChromeSpec.dockLiftDp

/** A single shared height and bottom inset for root, reader and drama rails. */
// 22轮18：高度从 fontScale 1.0 起随字号增长（旧版 1.25 前恒 62，
// 大字体标签被 dock 上下裁切）；clearance 共用本函数保持一致。
// Archive 阅读底栏固定 62dp，大字体下高度差待真机对齐。
internal fun navigationHeight(fontScale: Float): Int =
    YzChromeSpec.dockHeightDp +
        ceil((fontScale.coerceAtLeast(1f) - 1f) * 16f).toInt()

@Composable
internal fun bottomBarClearance(): Dp =
    (navigationHeight(LocalDensity.current.fontScale) + NavLift).dp +
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

/** Extra scrollable tail space, never a separate painted bottom slot. */
val LocalBottomBarClearance = staticCompositionLocalOf { 0.dp }

/**
 * 居中紧凑 dock 的格宽（纯逻辑，可单测）。
 * 底栏不再整宽平铺：每格取自然宽度并聚簇居中，两侧留给内容透气。
 * 自然格宽随字号略涨（标签不截断），但总宽不超屏宽减两侧边距；
 * 窄屏（折叠屏外屏等）时等比收窄，格宽下限 40dp 保证仍可点。
 */
internal fun navDockCellDp(maxWidthDp: Float, count: Int, fontScale: Float): Float {
    if (count <= 0) return 0f
    val natural = 54f + (fontScale.coerceIn(1f, 1.6f) - 1f) * 16f
    val available = (maxWidthDp - 24f - 8f).coerceAtLeast(0f) / count
    return minOf(natural, available).coerceAtLeast(minOf(40f, available))
}

/** dock 总宽 = 格宽 × 项数 + 内边距 8dp；居中锚定时两侧随项数对称内收。 */
internal fun navDockWidthDp(maxWidthDp: Float, count: Int, fontScale: Float): Float =
    if (count <= 0) 0f else navDockCellDp(maxWidthDp, count, fontScale) * count + 8f
