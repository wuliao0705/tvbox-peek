package dev.yingzhou.app.ui

/**
 * 氛围底预渲染位图尺寸（优化56 路C 启动滚动）：
 * 氛围底全是渐变/光晕/低 alpha 水痕，没有需要逐像素锐利的细节，
 * 全屏原尺寸位图（1080×2400 ≈ 10MB）每帧贴图与主题切换重绘都贵。
 * 长边封顶 [MAX_LONG_EDGE] 后等比缩小、绘制时双线性放大铺满：
 * 1080×2400 → 576×1280，像素量降到约 1/3.5，内存与贴图带宽同降；
 * 小屏/小窗（长边未超限）原尺寸不放大、不缩小，观感零变化。
 * 水痕细线放大后略柔——本就是低 alpha 背景纹理，真机判读见报告。
 */
internal object BackdropScaleRules {

    /** 预渲染位图长边上限（px）。 */
    const val MAX_LONG_EDGE = 1280

    /**
     * 返回 (渲染宽, 渲染高)；任一维 ≤0 回 (0,0) 表示不渲染。
     * 等比缩放且不放大：结果长边 ≤ [MAX_LONG_EDGE]、短边 ≥1。
     */
    fun renderSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
        if (widthPx <= 0 || heightPx <= 0) return 0 to 0
        val longEdge = maxOf(widthPx, heightPx)
        if (longEdge <= MAX_LONG_EDGE) return widthPx to heightPx
        val scale = MAX_LONG_EDGE.toFloat() / longEdge
        return (widthPx * scale).toInt().coerceAtLeast(1) to
            (heightPx * scale).toInt().coerceAtLeast(1)
    }

    /** 渲染缩放比（渲染长边/原长边），dp 绘制密度须同乘此比保持版式比例。 */
    fun scaleOf(widthPx: Int, heightPx: Int): Float {
        val (rw, rh) = renderSize(widthPx, heightPx)
        if (rw <= 0 || rh <= 0) return 1f
        return maxOf(rw, rh).toFloat() / maxOf(widthPx, heightPx)
    }
}
