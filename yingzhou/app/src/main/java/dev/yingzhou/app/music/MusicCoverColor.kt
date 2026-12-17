package dev.yingzhou.app.music

// 作者：无聊
// 封面取色（纯逻辑可单测）：思路借 InnerTune/InterTune 播放页按
// 封面主色染背景，独立重写、不抄代码、不引 Palette 依赖。
// 输入是缩小后封面位图的 ARGB 像素数组：按量化色桶聚类，
// 饱和度越高的桶权重越大（避开黑白灰底），取胜出桶的平均色；
// 全是无彩色时退回整体平均色；无可用像素返回 null（UI 用主题色）。

object MusicCoverColor {

    /**
     * @param pixels ARGB 像素（alpha<128 视为透明跳过）。
     * @return 不透明 ARGB 主色，或 null（无可用像素）。
     */
    fun dominant(pixels: IntArray): Int? {
        // 色桶：每通道量化到 4bit（16 档），键 = r4<<8|g4<<4|b4。
        val sumR = HashMap<Int, Long>()
        val sumG = HashMap<Int, Long>()
        val sumB = HashMap<Int, Long>()
        val weight = HashMap<Int, Double>()
        var totalR = 0L; var totalG = 0L; var totalB = 0L; var total = 0L
        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            totalR += r; totalG += g; totalB += b; total++
            val max = maxOf(r, g, b); val min = minOf(r, g, b)
            // 饱和度近似 (max-min)/max；无彩色权重压到 0.15，
            // 让有色区域（封面主体）胜过黑白灰背景。
            val sat = if (max == 0) 0.0 else (max - min).toDouble() / max
            val w = 0.15 + sat
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            sumR[key] = (sumR[key] ?: 0L) + r
            sumG[key] = (sumG[key] ?: 0L) + g
            sumB[key] = (sumB[key] ?: 0L) + b
            weight[key] = (weight[key] ?: 0.0) + w
        }
        if (total == 0L) return null
        val best = weight.maxByOrNull { it.value }?.key
            ?: return argb((totalR / total).toInt(),
                (totalG / total).toInt(), (totalB / total).toInt())
        // 胜出桶平均色需要像素个数：权重含饱和度系数不能当个数，
        // 用通道和除以该桶像素数——像素数另行统计太占内存，
        // 改为按权重占比估算不准；故桶内平均用「和 / 计数」，
        // 计数由第二次遍历胜出桶得到（像素已缩小，成本可忽略）。
        var count = 0L
        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 128) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            if (key == best) count++
        }
        if (count == 0L) return null
        return argb(
            ((sumR[best] ?: 0L) / count).toInt(),
            ((sumG[best] ?: 0L) / count).toInt(),
            ((sumB[best] ?: 0L) / count).toInt(),
        )
    }

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or
            (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
