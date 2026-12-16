package dev.yingzhou.app.player

// 作者：无聊
/**
 * 播放链路纯规则（无 Android 依赖，可单测）：选集/线路/续播/标注共用一套口径，
 * 避免详情页、播放页、自动下一集各写一份导致行为不一致。
 */
object PlaybackChainRules {

    /** 从 current 向 direction（+1/-1）找下一集可播（地址非空）序号；没有返回 null。 */
    fun stepPlayable(urls: List<String>, current: Int, direction: Int): Int? {
        if (direction == 0 || urls.isEmpty()) return null
        var i = current + if (direction > 0) 1 else -1
        while (i in urls.indices) {
            if (urls[i].isNotBlank()) return i
            i += if (direction > 0) 1 else -1
        }
        return null
    }

    /** 目标序号本身可播就用它，否则先向后、再向前找最近可播集；全空返回 null。 */
    fun nearestPlayable(urls: List<String>, target: Int): Int? {
        if (urls.isEmpty()) return null
        val start = target.coerceIn(0, urls.lastIndex)
        if (urls[start].isNotBlank()) return start
        return stepPlayable(urls, start, 1) ?: stepPlayable(urls, start, -1)
    }

    fun firstPlayable(urls: List<String>): Int? = urls.indexOfFirst { it.isNotBlank() }.takeIf { it >= 0 }

    /**
     * 续播决策：历史集在本线路内、进度超过 10 秒且未看完（距结尾 >15 秒）才算「继续播放」；
     * 已看完则指向下一集可播集（没有则回到本集重播）；无有效历史指向第一集可播集。
     */
    data class ResumeDecision(
        val episodeIndex: Int?,
        val positionMs: Long,
        val continuing: Boolean,
        val finishedAdvance: Boolean,
    )

    fun resumeDecision(
        urls: List<String>,
        historyEpisode: Int?,
        positionMs: Long,
        durationMs: Long,
    ): ResumeDecision {
        val first = firstPlayable(urls)
        val hist = historyEpisode?.takeIf { it in urls.indices && urls[it].isNotBlank() }
            ?: return ResumeDecision(first, 0L, continuing = false, finishedAdvance = false)
        val finished = durationMs > 0 && positionMs >= durationMs - 15_000L
        return when {
            finished -> {
                val next = stepPlayable(urls, hist, 1)
                if (next != null) ResumeDecision(next, 0L, continuing = false, finishedAdvance = true)
                else ResumeDecision(hist, 0L, continuing = false, finishedAdvance = false)
            }
            positionMs > 10_000L -> ResumeDecision(hist, positionMs, continuing = true, finishedAdvance = false)
            else -> ResumeDecision(hist, 0L, continuing = false, finishedAdvance = false)
        }
    }

    /** 播放时钟：不足一小时 mm:ss，满一小时 h:mm:ss（长片不再显示 125:30）。 */
    fun clock(ms: Long): String {
        val total = ms.coerceAtLeast(0L) / 1000L
        val h = total / 3600L
        val m = total % 3600L / 60L
        val s = total % 60L
        return if (h > 0) "%d:%02d:%02d".format(java.util.Locale.ROOT, h, m, s)
        else "%02d:%02d".format(java.util.Locale.ROOT, m, s)
    }

    /**
     * 站源徽标（选站器标注）：网盘 Guard 需登录优先标注，其次 CMS 直连，
     * 不支持的 JS/未知类型明说；普通 JAR/PY 不加徽标避免噪音。
     */
    fun siteBadge(kindName: String, needsPanConfig: Boolean): String = when {
        needsPanConfig -> "网盘 · 需登录"
        kindName == "CMS_JSON" || kindName == "CMS_XML" || kindName == "CMS" -> "CMS 直连"
        kindName == "T4" -> "T4 直连"
        kindName == "JAVASCRIPT" -> "JS 源 · 不支持"
        kindName == "UNKNOWN" -> "类型未知 · 不支持"
        kindName == "LIVE_M3U" || kindName == "LIVE_TXT" -> "直播"
        else -> ""
    }

    /** danmu_api 候选 url 可能是相对路径，按服务 base 归一为绝对地址；非法返回空。 */
    fun resolveCandidateUrl(base: String, url: String): String {
        val raw = url.trim()
        if (raw.isBlank()) return ""
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val normalizedBase = DanmuApi.normalizeBase(base)
        if (normalizedBase.isBlank()) return ""
        return when {
            raw.startsWith("//") -> normalizedBase.substringBefore("://") + ":" + raw
            raw.startsWith("/") -> {
                // normalizedBase 形如 scheme://host[/prefix]，根相对路径挂到 scheme://host
                val schemeEnd = normalizedBase.indexOf("://")
                val hostEnd = if (schemeEnd >= 0) normalizedBase.indexOf('/', schemeEnd + 3) else -1
                val host = if (hostEnd >= 0) normalizedBase.substring(0, hostEnd) else normalizedBase
                host + raw
            }
            else -> "$normalizedBase/$raw"
        }
    }
}
