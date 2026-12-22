package dev.yingzhou.app.player

/**
 * 弹幕过滤规则（蒸馏自 animeko 的弹幕云过滤与 Kazumi 的规则思路，只学思路不抄代码）。
 *
 * 本地规则与云端下发规则可合并：关键词/正则取并集，本地白名单优先于一切屏蔽，
 * 这样云端误杀的词用户能在本地放行。纯逻辑，可单测。
 */
object DanmakuFilterRules {

    data class Rules(
        /** 屏蔽关键词（子串，忽略大小写）。 */
        val blockedKeywords: List<String> = emptyList(),
        /** 屏蔽正则（无效正则会被忽略并可通过 [invalidPatterns] 查出）。 */
        val blockedPatterns: List<String> = emptyList(),
        /** 白名单关键词：命中则永不屏蔽（本地放行云端误杀）。 */
        val allowedKeywords: List<String> = emptyList(),
        /** 屏蔽的弹幕模式（4=底部、5=顶部、其余=滚动）。 */
        val blockedModes: Set<Int> = emptySet(),
        /** 超长弹幕屏蔽阈值（字符数），0=不限。 */
        val maxLength: Int = 0,
        /** 同文去重窗口 ms：窗口内重复文本只保留第一条，0=不去重。 */
        val dedupeWindowMs: Long = 0L,
    ) {
        val isEmpty: Boolean get() = blockedKeywords.isEmpty() && blockedPatterns.isEmpty() &&
            blockedModes.isEmpty() && maxLength <= 0 && dedupeWindowMs <= 0L
    }

    /** 合并本地与云端规则：屏蔽取并集，白名单只认本地（云端不能放行本地屏蔽）。 */
    fun merge(local: Rules, cloud: Rules): Rules = Rules(
        blockedKeywords = (local.blockedKeywords + cloud.blockedKeywords).distinct(),
        blockedPatterns = (local.blockedPatterns + cloud.blockedPatterns).distinct(),
        allowedKeywords = local.allowedKeywords.distinct(),
        blockedModes = local.blockedModes + cloud.blockedModes,
        maxLength = listOf(local.maxLength, cloud.maxLength).filter { it > 0 }.minOrNull() ?: 0,
        dedupeWindowMs = maxOf(local.dedupeWindowMs, cloud.dedupeWindowMs),
    )

    /** 规则里写错的正则，UI 可提示用户修正而不是静默失效。 */
    fun invalidPatterns(rules: Rules): List<String> =
        rules.blockedPatterns.filter { runCatching { Regex(it) }.isFailure }

    fun apply(comments: List<DanmakuComment>, rules: Rules): List<DanmakuComment> {
        if (rules.isEmpty) return comments
        val keywords = rules.blockedKeywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val allowed = rules.allowedKeywords.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        val patterns = rules.blockedPatterns.mapNotNull { runCatching { Regex(it) }.getOrNull() }
        // 优化22吸收（AkDanmaku/Kazumi 重复合并思路）：窗口内重复弹幕不再
        // 静默丢弃，合并计数拼到保留条尾部「×N」，既防刷屏又看得见热度。
        val kept = ArrayList<DanmakuComment>()
        val counts = ArrayList<Int>()
        val anchor = HashMap<String, Pair<Long, Int>>() // 归一文本 -> (保留条时间, kept 下标)
        for (comment in comments) {
            val text = comment.text.trim()
            if (text.isEmpty()) continue
            val lower = text.lowercase()
            if (allowed.none { it in lower }) {
                if (comment.mode in rules.blockedModes) continue
                if (rules.maxLength > 0 && text.length > rules.maxLength) continue
                if (keywords.any { it in lower }) continue
                if (patterns.any { it.containsMatchIn(text) }) continue
            }
            if (rules.dedupeWindowMs > 0L) {
                val key = lower.replace(MERGE_NOISE, "")
                val hit = anchor[key]
                if (hit != null && comment.timeMs - hit.first < rules.dedupeWindowMs &&
                    comment.timeMs >= hit.first) {
                    counts[hit.second] = counts[hit.second] + 1
                    continue
                }
                anchor[key] = comment.timeMs to kept.size
            }
            kept += comment
            counts += 1
        }
        if (counts.all { it <= 1 }) return kept
        return kept.mapIndexed { i, c ->
            if (counts[i] > 1) c.copy(text = "${c.text.trim()} ×${counts[i]}") else c
        }
    }

    private val MERGE_NOISE = Regex("[\\s，。！？!?~～、,.…]+")
}
