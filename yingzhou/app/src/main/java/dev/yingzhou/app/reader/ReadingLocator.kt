package dev.yingzhou.app.reader

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * 阅读定位锚点（蒸馏自 readium/kotlin-toolkit 的 Locator 思路，只学模型不抄代码）。
 *
 * 旧进度只存「章节下标 + 字符偏移」：书源换版、章节增删、正文清洗规则变化后
 * 偏移就漂了。锚点额外保存偏移前后的上下文片段与章节内比例，恢复时依次：
 * 原偏移上下文吻合 → 全文搜「前文+后文」→ 搜后文 → 搜前文 → 按比例估算。
 * 纯逻辑，可单测；序列化为一行字符串便于存 SharedPreferences/同步。
 */
object ReadingLocator {

    data class Locator(
        val chapterIndex: Int = 0,
        val charOffset: Int = 0,
        /** 偏移前至多 [CONTEXT] 字。 */
        val before: String = "",
        /** 偏移后至多 [CONTEXT] 字。 */
        val after: String = "",
        /** 章节内比例 0..1，正文大改时的最后兜底。 */
        val ratio: Float = 0f,
    )

    private const val CONTEXT = 24

    fun capture(chapterIndex: Int, text: String, charOffset: Int): Locator {
        val offset = charOffset.coerceIn(0, text.length)
        return Locator(
            chapterIndex = chapterIndex.coerceAtLeast(0),
            charOffset = offset,
            before = text.substring((offset - CONTEXT).coerceAtLeast(0), offset),
            after = text.substring(offset, (offset + CONTEXT).coerceAtMost(text.length)),
            ratio = if (text.isEmpty()) 0f else offset.toFloat() / text.length,
        )
    }

    /** 在（可能已变化的）正文中恢复偏移；正文为空返回 0。 */
    fun resolve(locator: Locator, text: String): Int {
        if (text.isEmpty()) return 0
        val offset = locator.charOffset.coerceIn(0, text.length)
        // 1. 原偏移处上下文仍吻合：正文没变，直接用。
        if (matchesAt(text, offset, locator)) return offset
        // 2. 前后文拼接搜索：正文有增删但锚点附近没变。
        if (locator.before.isNotEmpty() && locator.after.isNotEmpty()) {
            val joined = text.indexOf(locator.before + locator.after)
            if (joined >= 0) return joined + locator.before.length
        }
        // 3. 只搜后文（读到的下一句还在）/ 只搜前文（刚读完的那句还在）。
        if (locator.after.isNotEmpty()) {
            val found = nearestIndexOf(text, locator.after, offset)
            if (found >= 0) return found
        }
        if (locator.before.isNotEmpty()) {
            val found = nearestIndexOf(text, locator.before, offset - locator.before.length)
            if (found >= 0) return (found + locator.before.length).coerceAtMost(text.length)
        }
        // 4. 上下文全丢：按比例估算，好过跳回章首。
        return (locator.ratio.coerceIn(0f, 1f) * text.length).toInt().coerceIn(0, text.length)
    }

    private fun matchesAt(text: String, offset: Int, locator: Locator): Boolean {
        if (locator.before.isEmpty() && locator.after.isEmpty()) return true
        val beforeOk = locator.before.isEmpty() ||
            text.substring((offset - locator.before.length).coerceAtLeast(0), offset) == locator.before
        val afterOk = locator.after.isEmpty() ||
            text.substring(offset, (offset + locator.after.length).coerceAtMost(text.length)) == locator.after
        return beforeOk && afterOk
    }

    /** 多处命中时选离原偏移最近的一处，避免跳到重复句的另一处。 */
    private fun nearestIndexOf(text: String, needle: String, around: Int): Int {
        var best = -1
        var from = 0
        while (true) {
            val found = text.indexOf(needle, from)
            if (found < 0) break
            if (best < 0 || kotlin.math.abs(found - around) < kotlin.math.abs(best - around)) best = found
            from = found + 1
        }
        return best
    }

    /** 一行序列化：v1|章节|偏移|比例千分比|before|after（上下文 URL 编码防分隔符冲突）。 */
    fun encode(locator: Locator): String = listOf(
        "v1",
        locator.chapterIndex.toString(),
        locator.charOffset.toString(),
        (locator.ratio.coerceIn(0f, 1f) * 1000).toInt().toString(),
        URLEncoder.encode(locator.before, "UTF-8"),
        URLEncoder.encode(locator.after, "UTF-8"),
    ).joinToString("|")

    fun decode(raw: String?): Locator? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.split("|")
        if (parts.size != 6 || parts[0] != "v1") return null
        return runCatching {
            Locator(
                chapterIndex = parts[1].toInt().coerceAtLeast(0),
                charOffset = parts[2].toInt().coerceAtLeast(0),
                ratio = (parts[3].toInt() / 1000f).coerceIn(0f, 1f),
                before = URLDecoder.decode(parts[4], "UTF-8"),
                after = URLDecoder.decode(parts[5], "UTF-8"),
            )
        }.getOrNull()
    }
}
