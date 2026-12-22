package dev.yingzhou.app.ui.medialist

/**
 * 海报解码尺寸分档（优化23 速度性能线）。
 *
 * 旧版 MediaPoster 恒定 size(360,540)：64/68dp 的列表行缩略图
 * （历史/收藏/搜索列表）实际只需约 180px 宽，却按 360 解码，
 * 像素量 4 倍、内存缓存占用同倍，滚动时解码与 GC 一起遭殃。
 * 按布局宽 × 密度取够清的最小档；标准网格卡（约 110dp）仍落
 * 360 档，与 CoverUrl.prefetch 的 360×540 预取同键命中不回退。
 */
internal object PosterSizeRules {

    /** 档位宽（px），高按海报 2:3 比例 = 宽 × 1.5。 */
    private val BUCKETS = intArrayOf(180, 270, 360, 540)

    /** 布局宽（dp）× 密度 → 解码档宽（px）；异常输入回标准档 360。 */
    fun bucketWidthPx(widthDp: Float, density: Float): Int {
        if (!widthDp.isFinite() || !density.isFinite() || widthDp <= 0f || density <= 0f) {
            return 360
        }
        val targetPx = widthDp * density
        return BUCKETS.firstOrNull { it >= targetPx } ?: BUCKETS.last()
    }

    fun bucketHeightPx(widthPx: Int): Int = widthPx * 3 / 2
}
