package dev.yingzhou.app.reader

// 作者：无聊
/**
 * 阅读专注标尺（学 Moon+ Reading Ruler）：正文上半透明高亮带，
 * 跟着视线走、上下拖动定位，默认关不扰人。
 * 纯逻辑可单测；位置以视口高度比例存（换章/旋转/字号变化都不丢），
 * 渲染与拖动手势在 SourceReaderScreen，开关/高度在舒适设置面板。
 */
object ReadingRulerRules {
    /** 带中心位置比例的合法区间：留边不让带整条滑出视口。 */
    const val MIN_POSITION = 0.05f
    const val MAX_POSITION = 0.95f
    const val DEFAULT_POSITION = 0.5f

    /** 带高（dp）合法区间与默认：约一行半正文。 */
    const val MIN_HEIGHT_DP = 20
    const val MAX_HEIGHT_DP = 80
    const val DEFAULT_HEIGHT_DP = 36

    fun clampPosition(position: Float): Float =
        if (position.isFinite()) position.coerceIn(MIN_POSITION, MAX_POSITION)
        else DEFAULT_POSITION

    fun clampHeightDp(heightDp: Int): Int = heightDp.coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP)

    /**
     * 拖动后的新位置：[dragDeltaPx] 为本次手势增量（下正上负），
     * 视口高度未知（<=0）时原地不动，避免除零跳位。
     */
    fun draggedPosition(current: Float, dragDeltaPx: Float, viewportHeightPx: Float): Float {
        if (!dragDeltaPx.isFinite() || viewportHeightPx <= 0f) return clampPosition(current)
        return clampPosition(clampPosition(current) + dragDeltaPx / viewportHeightPx)
    }

    /** 带顶边在视口中的像素偏移（中心定位、钳在视口内）。 */
    fun bandTopPx(position: Float, bandHeightPx: Float, viewportHeightPx: Float): Float {
        if (viewportHeightPx <= 0f || bandHeightPx <= 0f) return 0f
        val center = clampPosition(position) * viewportHeightPx
        return (center - bandHeightPx / 2f).coerceIn(0f, (viewportHeightPx - bandHeightPx).coerceAtLeast(0f))
    }

    /** 只在正文（非图片话）显示；关着一律不画、不占触摸。 */
    fun shouldShow(enabled: Boolean, isTextChapter: Boolean): Boolean =
        enabled && isTextChapter
}
