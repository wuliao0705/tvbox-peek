package dev.yingzhou.app.reader

/**
 * 屏幕/漫画文本翻译规划纯逻辑：OCR 区域规范化、合并、去重、服务选择、失败回退原文。
 * 思路参考 overlay-translator / Panelglass 的公开功能概念，只借鉴口径；
 * 不做 OCR、不擦字、不绘制，译文区域只映射回原坐标供 UI 对齐。
 */
object ScreenTextTranslationPlanner {
    /** 归一化坐标区域（0..1），text 为 OCR 原文。 */
    data class Region(
        val id: String,
        val x: Float, val y: Float, val width: Float, val height: Float,
        val text: String,
        val confidence: Float = 1f,
    )

    enum class Service { OFFLINE, ONLINE, NONE }

    data class Request(val cacheKey: String, val text: String, val regionIds: List<String>)
    data class Result(val regionId: String, val displayText: String, val translated: Boolean)

    /** 过滤无效/低置信区域并夹坐标到画面内；空白文本丢弃。 */
    fun normalize(regions: List<Region>, minConfidence: Float = 0.5f): List<Region> =
        regions.mapNotNull { r ->
            val text = r.text.trim()
            if (text.isEmpty() || r.confidence < minConfidence) return@mapNotNull null
            if (r.width <= 0f || r.height <= 0f) return@mapNotNull null
            val x = r.x.coerceIn(0f, 1f)
            val y = r.y.coerceIn(0f, 1f)
            val w = r.width.coerceAtMost(1f - x)
            val h = r.height.coerceAtMost(1f - y)
            if (w <= 0f || h <= 0f) null else r.copy(x = x, y = y, width = w, height = h, text = text)
        }

    /** 阅读顺序：先按行（y 接近视为同行）再按 x；不依赖输入顺序。 */
    fun readingOrder(regions: List<Region>): List<Region> =
        regions.sortedWith(compareBy<Region> { (it.y * 20).toInt() }.thenBy { it.x }.thenBy { it.id })

    /** 同行相邻区域合并为一条翻译请求（间隙小于行高一半），保留全部 regionId。 */
    fun mergeRequests(regions: List<Region>, sourceLang: String, targetLang: String): List<Request> {
        val ordered = readingOrder(normalize(regions))
        val groups = mutableListOf<MutableList<Region>>()
        for (r in ordered) {
            val last = groups.lastOrNull()?.lastOrNull()
            val sameLine = last != null &&
                kotlin.math.abs((last.y + last.height / 2) - (r.y + r.height / 2)) < maxOf(last.height, r.height) / 2 &&
                r.x - (last.x + last.width) < maxOf(last.height, r.height) / 2 &&
                r.x >= last.x
            if (sameLine) groups.last() += r else groups += mutableListOf(r)
        }
        // 相同文本去重：一次请求覆盖多个区域
        val byKey = LinkedHashMap<String, Request>()
        for (g in groups) {
            val text = g.joinToString(" ") { it.text }
            val key = cacheKey(text, sourceLang, targetLang)
            val prev = byKey[key]
            byKey[key] = if (prev == null) Request(key, text, g.map { it.id })
            else prev.copy(regionIds = prev.regionIds + g.map { it.id })
        }
        return byKey.values.toList()
    }

    fun cacheKey(text: String, sourceLang: String, targetLang: String): String =
        "$sourceLang>$targetLang:" + text.trim().replace(Regex("\\s+"), " ").hashCode().toString(16)

    /** 服务选择：用户要离线或无网时只走离线；都不可用返回 NONE（调用方显示原文）。 */
    fun chooseService(offlineAvailable: Boolean, onlineAvailable: Boolean, preferOffline: Boolean): Service = when {
        preferOffline && offlineAvailable -> Service.OFFLINE
        onlineAvailable -> Service.ONLINE
        offlineAvailable -> Service.OFFLINE
        else -> Service.NONE
    }

    /** 译文映射回区域：翻译缺失/失败的区域保留原文，绝不生成空译文盖住原图。 */
    fun mapResults(regions: List<Region>, translations: Map<String, String>): List<Result> =
        regions.map { r ->
            val t = translations[r.id]?.trim().orEmpty()
            if (t.isEmpty()) Result(r.id, r.text, translated = false)
            else Result(r.id, t, translated = true)
        }
}
