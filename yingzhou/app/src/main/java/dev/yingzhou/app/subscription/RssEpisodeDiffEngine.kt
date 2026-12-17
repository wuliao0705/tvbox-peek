package dev.yingzhou.app.subscription

/**
 * RSS/播客节目增量差异（蒸馏自 SkyD666/PodAura 的 RSS 节目管理思路，只学概念，GPL 不抄代码）。
 * 身份优先 GUID，其次规范化 enclosure URL，最后标题+发布时间；元数据变化不算新节目；
 * 解析失败/空快照不清除已有条目；匹配后保留已听/进度。
 */
object RssEpisodeDiffEngine {
    data class Episode(val guid: String = "", val enclosureUrl: String = "", val title: String = "",
        val publishedAtMs: Long = 0L, val listened: Boolean = false, val progressMs: Long = 0L)
    data class Result(val episodes: List<Episode>, val newCount: Int, val updatedCount: Int, val keptOnFailure: Boolean)

    fun identity(e: Episode): String = when {
        e.guid.isNotBlank() -> "g:" + e.guid.trim()
        e.enclosureUrl.isNotBlank() -> "u:" + normalizeUrl(e.enclosureUrl)
        else -> "t:" + e.title.trim().lowercase() + "|" + e.publishedAtMs
    }
    fun normalizeUrl(u: String): String {
        var s = u.trim()
        val schemeEnd = s.indexOf("://")
        if (schemeEnd > 0) {
            val rest = s.substring(schemeEnd + 3)
            val slash = rest.indexOf('/')
            val host = if (slash >= 0) rest.substring(0, slash) else rest
            val path = if (slash >= 0) rest.substring(slash) else ""
            s = s.substring(0, schemeEnd).lowercase() + "://" + host.lowercase() + path
        }
        // 去掉常见追踪参数，避免同一节目因 utm 变化被当新节目
        val q = s.indexOf('?')
        if (q >= 0) {
            val kept = s.substring(q + 1).split('&').filter { p ->
                val k = p.substringBefore('=').lowercase()
                !k.startsWith("utm_") && k != "fbclid" && k != "gclid"
            }
            s = s.substring(0, q) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        }
        return s.trimEnd('/')
    }
    /** snapshotOk=false（304/空/解析失败）时原样保留旧列表，绝不清空。 */
    fun diff(old: List<Episode>, fresh: List<Episode>, snapshotOk: Boolean): Result {
        if (!snapshotOk || fresh.isEmpty()) return Result(old, 0, 0, keptOnFailure = true)
        val oldById = old.associateBy { identity(it) }
        val seen = mutableSetOf<String>()
        var newCount = 0; var updated = 0
        val merged = mutableListOf<Episode>()
        for (e in fresh) {
            val id = identity(e)
            if (!seen.add(id)) continue // 源内重复只留一条
            val prev = oldById[id]
            if (prev == null) { newCount++; merged += e }
            else {
                if (prev.title != e.title || prev.publishedAtMs != e.publishedAtMs) updated++
                merged += e.copy(listened = prev.listened, progressMs = prev.progressMs)
            }
        }
        val sorted = merged.sortedWith(compareByDescending<Episode> { it.publishedAtMs > 0 }
            .thenByDescending { it.publishedAtMs })
        return Result(sorted, newCount, updated, keptOnFailure = false)
    }
}
