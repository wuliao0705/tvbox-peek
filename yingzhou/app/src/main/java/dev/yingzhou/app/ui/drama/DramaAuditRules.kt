// 文件：app/src/main/java/dev/yingzhou/app/ui/drama/DramaAuditRules.kt
package dev.yingzhou.app.ui.drama

/** 短剧目录、续播与公开源准入的纯 Kotlin 审计规则。 */
internal object DramaAuditRules {
    private const val MAX_EPISODE_NUMBER = 1_000_000
    private const val MAX_HISTORY_ITEMS = 500
    private const val MAX_HISTORY_SCAN = 10_000
    private const val MAX_HISTORY_TOKEN_LENGTH = 8_192
    private const val MAX_SCRIPT_BYTES = 2_097_152
    private const val MAX_SINGLE_PRELOAD_BYTES = 8L * 1024L * 1024L

    private val episodePattern =
        Regex("""^(?:第\s*)?([+-]?\d+)\s*(?:集|话|話|期)?$""")

    private val homeDefinition =
        Regex("""(?m)^[ \t]*(?:async[ \t]+)?def[ \t]+homeContent[ \t]*\(""")
    private val detailDefinition =
        Regex("""(?m)^[ \t]*(?:async[ \t]+)?def[ \t]+detailContent[ \t]*\(""")
    private val playerDefinition =
        Regex("""(?m)^[ \t]*(?:async[ \t]+)?def[ \t]+playerContent[ \t]*\(""")

    private val paywallBypassPattern = Regex(
        """(?i)(?:绕过|绕开|破解|解锁).{0,24}(?:会员|付费|收费|vip)|(?:会员|付费|收费|vip).{0,24}(?:绕过|绕开|破解)"""
    )

    /**
     * 将阿拉伯数字集号解析为安全的正整数。
     * 拒绝 0、负数、溢出值和超大编号，避免无效集号进入目录下标逻辑。
     */
    fun parseEpisodeNumber(raw: String): Int? {
        if (raw.isEmpty() || raw.length > 256) return null

        val normalized = buildString(raw.length) {
            raw.forEach { char ->
                when {
                    char in '０'..'９' -> append(('0'.code + (char.code - '０'.code)).toChar())
                    char == '　' -> append(' ')
                    char == '＋' -> append('+')
                    char == '－' || char == '−' -> append('-')
                    else -> append(char)
                }
            }
        }.trim()

        val match = episodePattern.matchEntire(normalized) ?: return null
        val number = match.groupValues[1].toLongOrNull() ?: return null
        if (number !in 1L..MAX_EPISODE_NUMBER.toLong()) return null
        return number.toInt()
    }

    /**
     * 检查正整数集号是否从第 1 集开始连续。
     * 重复和无效编号不造成误报；遇到跳号立即返回，避免遍历巨大编号区间。
     */
    fun hasEpisodeGap(numbers: List<Int>): Boolean {
        val sorted = numbers.asSequence()
            .filter { it > 0 }
            .distinct()
            .sorted()
            .toList()

        var expected = 1
        for (number in sorted) {
            if (number > expected) return true
            if (number == expected) {
                if (expected == Int.MAX_VALUE) return false
                expected++
            }
        }
        return false
    }

    /**
     * 仅在状态明确表达完结时返回 true。
     * 否定或更新中状态优先处理，避免“未完结”等文本被“完结”子串误判。
     */
    fun isExplicitlyComplete(status: String): Boolean {
        if (status.isBlank()) return false
        val normalized = status
            .lowercase()
            .replace(Regex("""[\s　]+"""), "")

        val ongoingMarkers = listOf(
            "未完结",
            "尚未完结",
            "不完结",
            "更新中",
            "连载",
            "待更新",
            "更新至",
            "未更新完"
        )
        if (ongoingMarkers.any(normalized::contains)) return false

        val completedMarkers = listOf("已完结", "完结", "全剧终", "全集完")
        return completedMarkers.any(normalized::contains)
    }

    /**
     * 校验续播位置；距已知片尾不超过 1500ms 时重置，避免续播停在结束页。
     * 时长未知时保留正位置，供上层继续使用已有的精确历史校验。
     */
    fun resumePosition(positionMs: Long, durationMs: Long): Long {
        if (positionMs <= 0L) return 0L
        if (durationMs <= 0L) return positionMs
        if (positionMs >= durationMs) return 0L
        if (durationMs - positionMs <= 1_500L) return 0L
        return positionMs
    }

    /**
     * 将最新优先的历史 token 去空白、去重并限制扫描量和输出量。
     * 超长 token 直接丢弃，不截断 URL/token 后造成错误匹配。
     */
    fun dedupeHistoryTokens(newestFirst: List<String>): List<String> {
        val result = ArrayList<String>(minOf(newestFirst.size, MAX_HISTORY_ITEMS))
        val seen = HashSet<String>()

        val scanCount = minOf(newestFirst.size, MAX_HISTORY_SCAN)
        for (index in 0 until scanCount) {
            if (result.size >= MAX_HISTORY_ITEMS) break
            val raw = newestFirst[index]
            if (raw.length > MAX_HISTORY_TOKEN_LENGTH) continue
            val token = raw.trim()
            if (token.isEmpty() || !seen.add(token)) continue
            result.add(token)
        }
        return result
    }

    /**
     * 只准入经调用方确认公开免费的脚本；限制大小、拒绝付费绕过和红果解密，
     * 并要求存在首页及详情或播放方法，避免空脚本或仅伪造注释的脚本通过。
     */
    fun isPublicScriptAdmissible(script: String, publicFreeConfirmed: Boolean): Boolean {
        if (!publicFreeConfirmed || script.isEmpty()) return false
        if (script.length > MAX_SCRIPT_BYTES || script.isBlank()) return false
        if (script.toByteArray(Charsets.UTF_8).size > MAX_SCRIPT_BYTES) return false

        val lower = script.lowercase()
        val normalizedPolicyText = lower.replace(Regex("""\s+"""), " ")
        if (paywallBypassPattern.containsMatchIn(normalizedPolicyText)) return false

        val mentionsRedFruit = script.contains("红果") || lower.contains("hongguo")
        val containsDecryptionOperation = listOf("解密", "破解", "decrypt", "decode")
            .any(lower::contains)
        if (mentionsRedFruit && containsDecryptionOperation) return false

        return homeDefinition.containsMatchIn(script) &&
            (detailDefinition.containsMatchIn(script) || playerDefinition.containsMatchIn(script))
    }

    /**
     * 识别需要展示合法授权提示的付费墙文案；此规则只用于提示和拦截绕过行为。
     */
    fun requiresLegalPaywallPrompt(text: String): Boolean {
        if (text.isBlank()) return false
        val normalized = text.lowercase().replace('　', ' ')
        return listOf("付费", "会员", "vip", "试看", "充值", "解锁")
            .any(normalized::contains)
    }

    /**
     * 返回本次可用的预加载流量：受请求量、会话剩余额度和单次 8 MiB 上限约束。
     * 非正请求、非正额度或已超额均返回 0，不进行可能溢出的加法。
     */
    fun preloadBudgetBytes(
        requestedBytes: Long,
        sessionUsedBytes: Long,
        sessionCapBytes: Long
    ): Long {
        if (requestedBytes <= 0L || sessionUsedBytes < 0L || sessionCapBytes <= 0L) return 0L
        if (sessionUsedBytes >= sessionCapBytes) return 0L

        val remaining = sessionCapBytes - sessionUsedBytes
        return minOf(requestedBytes, remaining, MAX_SINGLE_PRELOAD_BYTES)
    }

    /**
     * 返回下一集下标；当前集无效、集数无效或下一集不存在时返回 null。
     */
    fun nextEpisodeIndex(currentIndex: Int, episodeCount: Int): Int? {
        if (episodeCount <= 0 || currentIndex < 0 || currentIndex >= episodeCount) return null
        if (currentIndex >= episodeCount - 1) return null
        return currentIndex + 1
    }

    /**
     * 处理横竖屏切换后的进度恢复：旧时长已到片尾时不恢复，
     * 否则按新时长再次检查片尾边界，时长未知时保留有效位置。
     */
    fun orientationRestorePosition(
        positionMs: Long,
        oldDurationMs: Long,
        newDurationMs: Long
    ): Long {
        if (positionMs <= 0L) return 0L
        if (oldDurationMs > 0L && resumePosition(positionMs, oldDurationMs) == 0L) return 0L
        return resumePosition(positionMs, newDurationMs)
    }
}
