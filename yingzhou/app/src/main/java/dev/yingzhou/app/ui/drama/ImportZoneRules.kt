package dev.yingzhou.app.ui.drama

/**
 * 导入源专区自适应命名（纯逻辑，可单测）。
 * 专区不预设「短剧」：导入的 py 可能是电影/剧集/动漫/综艺等，
 * 按源名 + 分类名判定内容类型，标题随内容走；判定不出就叫「导入源」。
 * 只有标记源（红果/黄果）或分类确含短剧词时才显示「短剧」。
 */
internal object ImportZoneRules {
    const val ZONE_LABEL = "导入源"

    data class Identity(val kind: String, val title: String, val searchHint: String)

    // 顺序即优先级：更具体的类型先认，避免「短剧」被「剧集」吞掉。
    private val KINDS: List<Pair<String, List<String>>> = listOf(
        "短剧" to listOf("短剧", "漫剧", "微短剧", "竖屏剧"),
        "动漫" to listOf("动漫", "动画", "番剧", "国漫", "日漫"),
        "电影" to listOf("电影", "影片", "4K", "蓝光"),
        "剧集" to listOf("电视剧", "剧集", "连续剧", "国产剧", "韩剧", "美剧", "港剧"),
        "综艺" to listOf("综艺"),
        "纪录" to listOf("纪录", "纪录片"),
        "直播" to listOf("直播", "电视台", "频道"),
        "音乐" to listOf("音乐", "歌曲", "MV"),
        "漫画" to listOf("漫画"),
        "听书" to listOf("听书", "有声", "小说"),
    )

    private fun cleanName(raw: String): String {
        val name = raw.trim().removeSuffix(".py").trim()
        // custom_UUID / 纯 UUID 文件名不是人话名，不展示。
        if (name.startsWith("custom_") || name.matches(Regex("[0-9a-fA-F-]{20,}"))) return ""
        return name.take(24)
    }

    fun classify(sourceName: String, adapter: String, categories: List<String>): Identity {
        val haystack = (listOf(sourceName) + categories).joinToString(" ")
        val kind = KINDS.firstOrNull { (_, words) -> words.any { haystack.contains(it) } }?.first
            ?: if (adapter == DramaRules.RED || adapter == DramaRules.YELLOW) "短剧" else "影视"
        val name = cleanName(sourceName)
        val title = when {
            name.isBlank() -> if (kind == "影视") ZONE_LABEL else "${kind}源"
            name.contains(kind) -> name
            kind == "影视" -> name
            else -> "$kind · $name"
        }
        return Identity(kind, title, "搜索$kind")
    }

    /** 来源列表副标题：自备源 + 内容类型，不预设短剧。 */
    fun sourceSubtitle(sourceName: String, adapter: String, categories: List<String> = emptyList()): String {
        val marked = when (adapter) {
            DramaRules.RED -> "红果"; DramaRules.YELLOW -> "黄果"; else -> null
        }
        val kind = classify(sourceName, adapter, categories).kind
        return if (marked != null) "自备源 · $marked · $kind" else "自备源 · $kind"
    }
}

/**
 * 导入源按内容类型分组（我的片库骨架）：当前源恒置顶一组，其余按 kind 分组、
 * 组内保原序；kind 判定复用 classify，不新编分类词表。
 */
internal fun <T> groupSourcesByKind(
    sources: List<T>,
    isCurrent: (T) -> Boolean,
    kindOf: (T) -> String,
): List<Pair<String, List<T>>> {
    if (sources.isEmpty()) return emptyList()
    val current = sources.filter(isCurrent)
    val rest = sources.filterNot(isCurrent).groupBy(kindOf)
    return buildList {
        if (current.isNotEmpty()) add("正在使用" to current)
        rest.forEach { (kind, items) -> add(kind to items) }
    }
}
