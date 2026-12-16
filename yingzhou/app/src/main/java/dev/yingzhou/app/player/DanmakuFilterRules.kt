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
        val lastSeen = HashMap<String, Long>()
        return comments.filter { comment ->
            val text = comment.text.trim()
            if (text.isEmpty()) return@filter false
            val lower = text.lowercase()
            if (allowed.any { it in lower }) return@filter keepDedupe(text, comment.timeMs, rules, lastSeen)
            if (comment.mode in rules.blockedModes) return@filter false
            if (rules.maxLength > 0 && text.length > rules.maxLength) return@filter false
            if (keywords.any { it in lower }) return@filter false
            if (patterns.any { it.containsMatchIn(text) }) return@filter false
            keepDedupe(text, comment.timeMs, rules, lastSeen)
        }
    }

    private fun keepDedupe(
        text: String,
        timeMs: Long,
        rules: Rules,
        lastSeen: MutableMap<String, Long>,
    ): Boolean {
        if (rules.dedupeWindowMs <= 0L) return true
        val key = text.lowercase()
        val last = lastSeen[key]
        if (last != null && timeMs - last < rules.dedupeWindowMs) return false
        lastSeen[key] = timeMs
        return true
    }
}
