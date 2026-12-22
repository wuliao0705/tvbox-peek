package dev.yingzhou.app.gapfix

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 无障碍/大字体/对比度策略（纯逻辑）。
 *
 * 背景：主题/壁纸自由搭配时文字可能被背景吞掉；系统字体放大到
 * 1.3–2.0 时固定高度卡片会裁字。本对象提供 WCAG 对比度计算与
 * 字体缩放分桶，主题与各区块共用同一判定，避免各自拍脑袋。
 */
object A11yPolicy {

    /** WCAG 相对亮度，入参为 0xRRGGBB。 */
    fun relativeLuminance(rgb: Int): Double {
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        val r = channel((rgb shr 16) and 0xFF)
        val g = channel((rgb shr 8) and 0xFF)
        val b = channel(rgb and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    /** 对比度比值 1.0–21.0。 */
    fun contrastRatio(fgRgb: Int, bgRgb: Int): Double {
        val l1 = relativeLuminance(fgRgb)
        val l2 = relativeLuminance(bgRgb)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    /** 正文需 ≥4.5，大字（≥18sp 或粗体≥14sp）需 ≥3.0。 */
    fun isReadable(fgRgb: Int, bgRgb: Int, largeText: Boolean = false): Boolean =
        contrastRatio(fgRgb, bgRgb) >= if (largeText) 3.0 else 4.5

    enum class FontBucket { NORMAL, LARGE, XLARGE }

    /** 系统 fontScale 分桶：≥1.3 大字体布局（减列数/放宽行高），≥1.6 超大。 */
    fun fontBucket(fontScale: Float): FontBucket = when {
        fontScale >= 1.6f -> FontBucket.XLARGE
        fontScale >= 1.3f -> FontBucket.LARGE
        else -> FontBucket.NORMAL
    }

    /** 网格列数随字体放大递减，最少 1 列，避免大字体下卡片挤成一条。 */
    fun columnsFor(baseColumns: Int, fontScale: Float): Int {
        val drop = when (fontBucket(fontScale)) {
            FontBucket.NORMAL -> 0
            FontBucket.LARGE -> 1
            FontBucket.XLARGE -> 2
        }
        return (baseColumns - drop).coerceAtLeast(1)
    }

    /**
     * 有效字号缩放 = 系统 × App 字号 × 主题字号，但复合封顶（优化26-B）：
     * 三者此前无上限相乘，系统 2.0 × App 1.30 × 主题 1.20 ≈ 3.1 倍，
     * 固定高卡片/底栏/页头全被撑爆。封顶口径不压系统无障碍档：
     * 上限 = max(系统档, 1.6)，即系统已放大时 App/主题不再叠加放大，
     * 系统正常时 App+主题合力最多 1.6 倍；用户主动调小（乘数 <1）照常生效。
     * 入参非有限/非正回退 1.0，避免坏主题把全 App 字号打没。
     */
    fun effectiveFontScale(system: Float, app: Float, theme: Float): Float {
        fun sane(v: Float) = if (v.isFinite() && v > 0f) v else 1f
        val sys = sane(system)
        val product = sys * sane(app) * sane(theme)
        return product.coerceAtMost(maxOf(sys, 1.6f))
    }

    /** 最小触控目标 48dp：图标按钮实际尺寸不足时应补 padding 到此值。 */
    const val MIN_TOUCH_DP = 48
    fun touchPaddingDp(contentDp: Int): Int =
        ((MIN_TOUCH_DP - contentDp).coerceAtLeast(0) + 1) / 2
}
