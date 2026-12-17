package dev.yingzhou.app.reader

/**
 * Legado 式加载规则（纯 Kotlin，无 Android 依赖，全 App 可复用）：
 * 相邻预加载窗口、并发上限、失败分类与退避重试、换线对齐、目录快速定位、内存 LRU。
 * 阅读章节先落地；影视选集/短剧/音乐/网盘列表可直接复用同一套原语（见交付报告推广清单）。
 */

/** 加载失败分类：决定是否自动重试、退避时长、是否提示登录/换线。 */
enum class LoadFailureKind { NETWORK, TIMEOUT, SERVER, RATE_LIMIT, AUTH, NOT_FOUND, PARSE_EMPTY, UNKNOWN }

object LegadoLoadRules {
    /**
     * 按错误文案/HTTP 状态分类。顺序重要：登录失效优先于普通 403 反爬，
     * 限流优先于 5xx，空正文（解析成功但无内容）单独成类以便换线而不是死重试。
     */
    fun classify(message: String?, httpCode: Int = 0): LoadFailureKind {
        val text = message.orEmpty()
        val lower = text.lowercase()
        return when {
            httpCode == 401 || listOf("请登录", "未登录", "登录失效", "登录已过期", "重新登录",
                "token失效", "token已过期", "unauthorized", "login required", "login_required")
                .any { it in lower || it in text } -> LoadFailureKind.AUTH
            httpCode == 429 || listOf("频繁", "限流", "rate limit", "too many requests", "请求过快")
                .any { it in lower || it in text } -> LoadFailureKind.RATE_LIMIT
            httpCode == 404 || httpCode == 410 || "不存在" in text && "章节" in text -> LoadFailureKind.NOT_FOUND
            httpCode in 500..599 -> LoadFailureKind.SERVER
            listOf("超时", "timeout", "timed out").any { it in lower || it in text } -> LoadFailureKind.TIMEOUT
            listOf("没有可阅读", "没有返回章节", "没有返回正文", "正文为空", "内容为空", "没有图片", "未提供可用正文", "缺少正文",
                "没有返回", "未返回内容", "empty content", "no content").any { it in lower || it in text } -> LoadFailureKind.PARSE_EMPTY
            listOf("网络", "连接", "unable to resolve", "failed to connect", "connection", "socket",
                "ioexception", "network").any { it in lower || it in text } -> LoadFailureKind.NETWORK
            else -> LoadFailureKind.UNKNOWN
        }
    }

    /** 自动重试次数上限（不含首次）：登录/不存在不重试，空正文只试一次后建议换线。 */
    fun maxAutoRetries(kind: LoadFailureKind): Int = when (kind) {
        LoadFailureKind.NETWORK, LoadFailureKind.TIMEOUT, LoadFailureKind.SERVER -> 2
        LoadFailureKind.RATE_LIMIT -> 1
        LoadFailureKind.PARSE_EMPTY, LoadFailureKind.UNKNOWN -> 1
        LoadFailureKind.AUTH, LoadFailureKind.NOT_FOUND -> 0
    }

    /** 指数退避（毫秒），attempt 从 0 起；限流退避更长，上限封顶避免阅读卡死。 */
    fun backoffMillis(kind: LoadFailureKind, attempt: Int): Long {
        val base = if (kind == LoadFailureKind.RATE_LIMIT) 2_000L else 400L
        val cap = if (kind == LoadFailureKind.RATE_LIMIT) 8_000L else 3_200L
        var value = base
        repeat(attempt.coerceIn(0, 6)) { value = minOf(cap, value * 2) }
        return minOf(cap, value)
    }

    fun shouldAutoRetry(kind: LoadFailureKind, attempt: Int): Boolean =
        attempt in 0 until maxAutoRetries(kind)

    /** 失败时给用户的下一步建议（与自动重试/换线/登录按钮配套，不编造）。 */
    fun advice(kind: LoadFailureKind, hasOtherLine: Boolean): String = when (kind) {
        LoadFailureKind.AUTH -> "登录状态可能已失效，重新登录后再打开本章"
        LoadFailureKind.PARSE_EMPTY -> if (hasOtherLine) "本线未返回正文，可换线重试或稍后再试" else "源未返回正文，稍后再试或换书源"
        LoadFailureKind.RATE_LIMIT -> "源站限流，已放慢重试；也可稍后再打开"
        LoadFailureKind.NOT_FOUND -> "本章地址已失效，请从目录重新选择"
        LoadFailureKind.NETWORK, LoadFailureKind.TIMEOUT -> "网络不稳定，已自动重试；仍失败可手动重试"
        LoadFailureKind.SERVER -> "源站暂时异常，已自动重试"
        LoadFailureKind.UNKNOWN -> "加载失败，可重试或打开目录换章"
    }

    /**
     * 相邻章预加载窗口（Legado 流畅档：前后共 4 章）。
     * 优先级：下一章 > 上一章 > 下下章 > 再下一章；已缓存/越界由调用方过滤。
     */
    fun preloadWindow(current: Int, count: Int, ahead: Int = 3, behind: Int = 1): List<Int> {
        if (count <= 0 || current !in 0 until count) return emptyList()
        // ahead/behind 先夹到目录规模，防 Int 溢出与无界循环。
        val aheadC = ahead.coerceIn(0, count); val behindC = behind.coerceIn(0, count)
        val order = ArrayList<Int>()
        var step = 1
        while (order.size < aheadC + behindC && step <= maxOf(aheadC, behindC)) {
            if (step <= aheadC && step < count - current) order += current + step
            if (step <= behindC && step <= current) order += current - step
            step++
        }
        return order
    }

    /** 批量缓存窗口：从当前章起连续 size 章（不越界）。 */
    fun downloadWindow(current: Int, count: Int, size: Int = 10): List<Int> =
        if (count <= 0 || current !in 0 until count) emptyList()
        else (current until current + minOf(count - current, size.coerceAtLeast(1))).toList()

    /**
     * 并发上限：LEGADO 同源 JS 规则有串行门锁，预加载并发大于 1 只会在门锁
     * 前排队，堵住前台段评/章评面板的桥调用，故预加载串行 1；
     * PYTHON 源无此门锁可 3；下载是用户主动操作，封顶 3 防限流。
     */
    fun concurrency(sourceKind: String, download: Boolean): Int = when {
        download -> 3
        sourceKind == "LEGADO" -> 1
        else -> 3
    }

    /** 换线目标：其他线路中章节数与当前线最接近者优先（同章大概率同序），返回 (group, index)。 */
    fun failoverTarget(groupSizes: List<Int>, currentGroup: Int, index: Int): Pair<Int, Int>? {
        val currentSize = groupSizes.getOrNull(currentGroup) ?: return null
        val candidates = groupSizes.indices.filter { it != currentGroup && groupSizes[it] > 0 }
        if (candidates.isEmpty()) return null
        val group = candidates.minWithOrNull(
            compareBy<Int>({ kotlin.math.abs(groupSizes[it] - currentSize) }, { it })) ?: return null
        return group to index.coerceIn(0, groupSizes[group] - 1)
    }

    /** 按百分比定位章节（目录快速定位/进度条跳章），fraction 0..1。 */
    fun indexAtFraction(count: Int, fraction: Float): Int =
        if (count <= 0) -1 else (fraction.coerceIn(0f, 1f) * (count - 1)).toInt().coerceIn(0, count - 1)

    /** 章节号解析：第12章/12/第十二章/卷三 第5话；解析不出返回 null。 */
    fun chapterNumber(title: String): Int? {
        val text = title.trim()
        Regex("""第\s*(\d{1,6})\s*[章话回节集]""").find(text)?.let { return it.groupValues[1].toIntOrNull() }
        Regex("""第\s*([零一二三四五六七八九十百千万两]{1,8})\s*[章话回节集]""").find(text)
            ?.let { return chineseNumber(it.groupValues[1]) }
        Regex("""^(\d{1,6})(?:\s|[.、:：-]|$)""").find(text)?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    fun chineseNumber(raw: String): Int? {
        val digits = mapOf('零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        val units = mapOf('十' to 10, '百' to 100, '千' to 1000, '万' to 10000)
        if (raw.isEmpty() || raw.any { it !in digits && it !in units }) return null
        var total = 0
        var section = 0
        var pending: Int? = null
        for (ch in raw) {
            val digit = digits[ch]
            if (digit != null) { pending = digit; continue }
            val unit = units.getValue(ch)
            if (unit == 10000) {
                section = (section + (pending ?: 0)) * unit
                total += section; section = 0
            } else {
                section += (pending ?: 1) * unit
            }
            pending = null
        }
        return total + section + (pending ?: 0)
    }

    /**
     * 目录快速定位：纯数字/第X章按章号精确找，找不到退回序号-1；
     * 文本按标题包含找第一个。返回 -1 表示没找到（不乱跳）。
     */
    fun locateChapter(titles: List<String>, query: String): Int {
        val q = query.trim()
        if (q.isEmpty() || titles.isEmpty()) return -1
        val number = q.toIntOrNull() ?: chapterNumber(q)
        if (number != null) {
            val exact = titles.indexOfFirst { chapterNumber(it) == number }
            if (exact >= 0) return exact
            if (number in 1..titles.size) return number - 1
            return -1
        }
        return titles.indexOfFirst { it.contains(q, ignoreCase = true) }
    }
}

/** 进度锚点：线路+章序+章内偏移+比例，紧凑编码可落盘/跨设备同步。 */
data class ChapterAnchor(val group: Int, val index: Int, val offset: Int, val fraction: Float) {
    fun encode(): String = "$group|$index|$offset|${fraction.coerceIn(0f, 1f)}"
    companion object {
        fun decode(raw: String?): ChapterAnchor? {
            val parts = raw?.split('|') ?: return null
            if (parts.size != 4) return null
            val group = parts[0].toIntOrNull() ?: return null
            val index = parts[1].toIntOrNull() ?: return null
            val offset = parts[2].toIntOrNull() ?: return null
            val fraction = parts[3].toFloatOrNull() ?: return null
            if (group < 0 || index < 0 || offset < 0) return null
            return ChapterAnchor(group, index, offset, fraction.coerceIn(0f, 1f))
        }

        /** 锚点落到新目录：章序越界夹取，偏移按新章长度夹取，比例兜底。 */
        fun resolve(anchor: ChapterAnchor, groupSizes: List<Int>, chapterLength: Int): ChapterAnchor? {
            if (groupSizes.isEmpty()) return null
            val group = anchor.group.coerceIn(0, groupSizes.lastIndex)
            if (groupSizes[group] <= 0) return null
            val index = anchor.index.coerceIn(0, groupSizes[group] - 1)
            val offset = if (chapterLength > 0) {
                val byOffset = anchor.offset.coerceIn(0, chapterLength)
                if (byOffset > 0) byOffset else (anchor.fraction * chapterLength).toInt()
            } else anchor.offset
            return ChapterAnchor(group, index, offset, anchor.fraction)
        }
    }
}

/**
 * 通用内存 LRU（条数+体积双上限）：章节秒开、封面/列表复用同一原语。
 * sizeOf 返回单条体积（字符/字节），超单条上限不入缓存。
 */
class MemoryLruCache<K, V>(
    private val maxEntries: Int,
    private val maxSize: Long,
    private val sizeOf: (V) -> Long,
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var totalSize = 0L

    @Synchronized fun get(key: K): V? = map[key]

    @Synchronized fun put(key: K, value: V) {
        val size = sizeOf(value).coerceAtLeast(0)
        map.remove(key)?.let { totalSize -= sizeOf(it).coerceAtLeast(0) }
        if (size > maxSize || maxEntries <= 0) return
        map[key] = value
        totalSize += size
        val iterator = map.entries.iterator()
        while ((map.size > maxEntries || totalSize > maxSize) && iterator.hasNext()) {
            val eldest = iterator.next()
            if (eldest.key == key && map.size == 1) break
            totalSize -= sizeOf(eldest.value).coerceAtLeast(0)
            iterator.remove()
        }
    }

    @Synchronized fun remove(key: K) {
        map.remove(key)?.let { totalSize -= sizeOf(it).coerceAtLeast(0) }
    }

    @Synchronized fun clear() { map.clear(); totalSize = 0 }
    @Synchronized fun size(): Int = map.size
    @Synchronized fun contains(key: K): Boolean = map.containsKey(key)
}
