package dev.yingzhou.app.ui.search

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.gapfix.SearchRank
import dev.yingzhou.app.ui.player.SearchSource
import dev.yingzhou.app.ui.player.SourceSearchGroup
import dev.yingzhou.app.ui.player.SourceSearchResult
import java.util.Locale

/**
 * 搜索纯逻辑：评分/元信息拼装、历史建议、来源计数、结果筛选。
 * 全部只用真实字段，缺失即隐藏，绝不编造热门词或评分。
 */

/** 豆瓣分优先于站内分；0 / 空 / 非数字 / 超出 0–10 一律视为无评分。 */
internal fun searchScoreLabel(vod: Vod): String? {
    val douban = parseSearchScore(vod.vodDoubanScore)
    if (douban != null) return "豆瓣 " + formatSearchScore(douban)
    val score = parseSearchScore(vod.vodScore) ?: return null
    return "评分 " + formatSearchScore(score)
}

internal fun parseSearchScore(raw: String): Double? {
    val value = raw.trim().toDoubleOrNull() ?: return null
    return value.takeIf { it > 0.0 && it <= 10.0 }
}

private fun formatSearchScore(value: Double): String =
    String.format(Locale.US, "%.1f", value)

/** 年份 · 地区 · 类型 · 更新备注：空字段跳过，重复段去重，备注过长截断防撑卡。 */
internal fun searchMetaLine(vod: Vod): String = listOf(
    vod.vodYear.trim(),
    vod.vodArea.trim(),
    vod.typeName.trim(),
    normalizeSearchRemarks(vod.vodRemarks),
).filter { it.isNotBlank() }.distinct().joinToString(" · ")

/** 卡片来源标注：接口名 · 站源名，同名去重；全空返回空串由 UI 隐藏。 */
internal fun searchSourceLabel(source: SearchSource): String =
    listOf(source.groupName, source.name)
        .filter { it.isNotBlank() }.map { dev.yingzhou.app.data.FriendlySourceName.of(it) }
        .distinct().joinToString(" · ")

/**
 * 输入建议只来自本机搜索历史（真实数据）：包含匹配、排除与当前输入完全相同的词。
 * 打字不发任何请求，点选建议才提交搜索。
 */
internal fun searchHistorySuggestions(
    history: List<String>,
    keyword: String,
    limit: Int = 6,
): List<String> {
    val query = keyword.trim()
    if (query.isEmpty() || limit <= 0) return emptyList()
    return history.filter { word ->
        val value = word.trim()
        value.isNotEmpty() &&
            !value.equals(query, ignoreCase = true) &&
            value.contains(query, ignoreCase = true)
    }.distinctBy { it.trim().lowercase() }.take(limit)
}

/** 可搜索来源数 to 其中支持快速搜索数，均为目录真实计数。 */
internal fun searchSourceCounts(sources: List<SearchSource>): Pair<Int, Int> {
    val searchable = sources.filter { it.searchable }
    return searchable.size to searchable.count { it.quickSearch }
}

/** 目录刷新后剔除已失效的已选来源 id，避免提交时范围被静默过滤成空。 */
internal fun pruneSelectedSources(selected: Set<String>, sources: List<SearchSource>): Set<String> {
    if (selected.isEmpty()) return selected
    val ids = sources.mapTo(HashSet()) { it.id }
    val pruned = selected.filterTo(LinkedHashSet()) { it in ids }
    return if (pruned.size == selected.size) selected else pruned
}

/**
 * 本地筛选：来源名/接口名命中则整组保留，片名命中只留命中条目。
 * 筛选词非空时不展示空组，避免一屏只有组头没有结果。
 */
internal fun visibleSearchGroups(
    groups: List<SourceSearchGroup>,
    filter: String,
): List<Pair<SourceSearchGroup, List<SourceSearchResult>>> {
    val query = filter.trim()
    return groups.mapNotNull { group ->
        val source = group.source
        val sourceMatches = query.isEmpty() ||
            source.name.contains(query, ignoreCase = true) ||
            source.groupName.contains(query, ignoreCase = true)
        val visible = if (sourceMatches) group.items
            else group.items.filter { it.vod.vodName.contains(query, ignoreCase = true) }
        when {
            query.isNotEmpty() && visible.isEmpty() -> null
            !sourceMatches && visible.isEmpty() -> null
            else -> group to visible
        }
    }
}

/**
 * 左右分栏左栏顺序：搜索进行中保持引擎原序（计数原地更新、不跳版）；
 * 搜完后无结果/失败的源沉底，有结果的保持原序在前。
 */
internal fun searchRailGroups(
    groups: List<SourceSearchGroup>,
    searching: Boolean,
): List<SourceSearchGroup> {
    if (searching) return groups
    return groups.sortedBy { group ->
        when {
            group.items.isNotEmpty() -> 0
            group.loading -> 1
            else -> 2
        }
    }
}

/**
 * 右侧默认展示的源：用户手动点过就尊重手动选择（源还在）；
 * 否则第一个有结果的源，再否则第一个源。无组返回 null。
 */
internal fun defaultSearchSourceId(
    groups: List<SourceSearchGroup>,
    manualId: String?,
): String? {
    if (manualId != null && groups.any { it.source.id == manualId }) return manualId
    return (groups.firstOrNull { it.items.isNotEmpty() } ?: groups.firstOrNull())?.source?.id
}

/**
 * 标题与关键词贴近程度：0 精确、1 前缀、2 包含、3 其他。
 * 比较前走 SearchRank 归一（全半角/标点/季与年份后缀），所以
 * 「庆余年第二季」对关键词「庆余年」算精确、「庆余年：外传」算前缀；
 * 归一后关键词为空（如只搜年份/标点）时退回原文小写比较，不误判全同级。
 */
internal fun searchTitleRank(keyword: String, title: String): Int {
    val normalizedQuery = SearchRank.normalizeKey(keyword)
    val query: String
    val name: String
    if (normalizedQuery.isNotEmpty()) {
        query = normalizedQuery
        name = SearchRank.normalizeKey(title)
    } else {
        query = keyword.trim().lowercase()
        name = title.trim().lowercase()
    }
    if (query.isEmpty() || name.isEmpty()) return 3
    return when {
        name == query -> 0
        name.startsWith(query) -> 1
        name.contains(query) -> 2
        else -> 3
    }
}

/**
 * 全局搜索单个来源组内排序：标题越贴近关键词越靠前
 * （精确 > 前缀 > 包含 > 其他），同级严格保持站点原序，
 * 「其他」只沉底不剔除（源站相关推荐仍可达）。组与组之间
 * 不重排，左栏来源顺序与自动选中不因排序跳版。
 */
internal fun sortSearchResultsByTitle(
    keyword: String,
    items: List<SourceSearchResult>,
): List<SourceSearchResult> {
    if (keyword.isBlank() || items.size < 2) return items
    return items.withIndex()
        .sortedWith(compareBy(
            { searchTitleRank(keyword, it.value.vod.vodName) },
            { it.index },
        ))
        .map { it.value }
}


/** ChiTV 经验：备注归一化，全N集/完结/更新至N集统一说法，其余原样截断。 */
internal fun normalizeSearchRemarks(raw: String): String {
    val s = raw.trim().replace(Regex("\\s+"), "")
    if (s.isBlank()) return ""
    Regex("更新至第?(\\d+)集").find(s)?.let { return "更新至${it.groupValues[1]}集" }
    Regex("全(\\d+)集").find(s)?.let { return "全${it.groupValues[1]}集" }
    if (s.contains("已完结") || s == "完结" || s.contains("全集完")) return "已完结"
    Regex("第(\\d+)集").find(s)?.let { return "更新至${it.groupValues[1]}集" }
    return raw.trim().take(24)
}
