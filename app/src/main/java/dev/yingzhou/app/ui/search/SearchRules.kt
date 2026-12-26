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

/** 聚合排序：相关度（精确置顶）/ 集数最多 / 最近更新（真实更新时间，缺失沉底）。 */
internal enum class SearchAggregateSort(val label: String) {
    RELEVANCE("相关度"), EPISODES("集数最多"), UPDATED("最近更新"),
}

/** 同一部片在多个来源的聚合卡：primary 为信息最全的一条，variants 为全部来源条目。 */
internal data class AggregatedSearchHit(
    val key: String,
    val primary: SourceSearchResult,
    val primarySource: SearchSource,
    val variants: List<Pair<SearchSource, SourceSearchResult>>,
    val sourceCount: Int,
    val maxEpisodes: Int,
    val qualityLabel: String?,
    val titleRank: Int,
)

private val SEARCH_YEAR = Regex("(19|20)\\d{2}")
private val SEARCH_SEASON = Regex(
    "(第[0-9一二三四五六七八九十]+季|season\\s*[0-9]+|s[0-9]{1,2}(?![0-9]))",
    RegexOption.IGNORE_CASE,
)

/**
 * 聚合键：归一标题 + 季 + 年份。SearchRank.normalizeKey 会剥季/年后缀，
 * 这里把季与年份单独拼回，避免第一季/第二季、不同年份同名片误合并；
 * 年份优先 vodYear，缺失再取标题尾年份，都没有留空（只与同样无年份的合并）。
 */
internal fun searchAggregateKey(vod: Vod): String {
    val season = SEARCH_SEASON.find(vod.vodName)?.value
        ?.lowercase()?.replace(Regex("\\s+"), "") ?: ""
    val year = SEARCH_YEAR.find(vod.vodYear)?.value
        ?: SEARCH_YEAR.findAll(vod.vodName).lastOrNull()?.value ?: ""
    return SearchRank.normalizeKey(vod.vodName) + "|" + season + "|" + year
}

/** 集数解析：只认备注里的真实集数说法，解析不到返回 0（不编造）。 */
internal fun searchEpisodeCount(vod: Vod): Int {
    val remarks = vod.vodRemarks.replace(Regex("\\s+"), "")
    return Regex("(?:更新至第?|全|第)(\\d+)集").find(remarks)
        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
}

/** 画质标注：只认片名/备注里明写的规格，缺失返回 null 由 UI 隐藏。 */
internal fun searchQualityLabel(vod: Vod): String? {
    val text = (vod.vodName + " " + vod.vodRemarks).uppercase()
    return when {
        "4K" in text || "2160" in text -> "4K"
        "1080" in text -> "1080P"
        "720" in text -> "720P"
        "蓝光" in text -> "蓝光"
        "高清" in text || Regex("\\bHD\\b").containsMatchIn(text) -> "高清"
        else -> null
    }
}

private fun searchQualityRank(label: String?): Int = when (label) {
    "4K" -> 5; "1080P" -> 4; "蓝光" -> 3; "720P" -> 2; "高清" -> 1; else -> 0
}

/** 更新时间数值化：抽数字串比较（2026-12-22 / 12-22 10:00 皆可），无时间返回 0。 */
internal fun searchUpdatedValue(vod: Vod): Long =
    vod.updateTime.filter { it.isDigit() }.take(14).toLongOrNull() ?: 0L

/**
 * 多源聚合：同名（归一标题+季+年份）合并一卡多源。
 * - sourceFilterId 非空只看该来源；filter 为本地文本筛选（片名/来源名命中）。
 * - primary 取信息最全：标题贴近 > 有海报 > 集数多 > 画质高 > 有评分。
 * - 排序：相关度=标题等级升序、同级来源多者前；集数/更新同理，精确命中恒置顶组内。
 */
internal fun aggregateSearchResults(
    keyword: String,
    groups: List<SourceSearchGroup>,
    sourceFilterId: String? = null,
    filter: String = "",
    sort: SearchAggregateSort = SearchAggregateSort.RELEVANCE,
): List<AggregatedSearchHit> {
    val query = filter.trim()
    val flat = groups
        .filter { sourceFilterId == null || it.source.id == sourceFilterId }
        .flatMap { group -> group.items.map { group.source to it } }
        .filter { (source, result) ->
            query.isEmpty() ||
                result.vod.vodName.contains(query, ignoreCase = true) ||
                source.name.contains(query, ignoreCase = true) ||
                source.groupName.contains(query, ignoreCase = true)
        }
        .distinctBy { (source, result) -> source.id + "\u0000" + result.key }
    val byKey = LinkedHashMap<String, MutableList<Pair<SearchSource, SourceSearchResult>>>()
    flat.forEach { entry ->
        val key = searchAggregateKey(entry.second.vod)
            .ifBlank { entry.second.key }
        byKey.getOrPut(key) { mutableListOf() } += entry
    }
    val hits = byKey.map { (key, variants) ->
        val ordered = variants.sortedWith(
            compareBy<Pair<SearchSource, SourceSearchResult>>(
                { searchTitleRank(keyword, it.second.vod.vodName) },
                { if (it.second.vod.vodPic.isBlank()) 1 else 0 },
                { -searchEpisodeCount(it.second.vod) },
                { -searchQualityRank(searchQualityLabel(it.second.vod)) },
                { if (searchScoreLabel(it.second.vod) == null) 1 else 0 },
            ))
        val (primarySource, primary) = ordered.first()
        AggregatedSearchHit(
            key = key,
            primary = primary,
            primarySource = primarySource,
            variants = ordered,
            sourceCount = ordered.map { it.first.id }.distinct().size,
            maxEpisodes = ordered.maxOf { searchEpisodeCount(it.second.vod) },
            qualityLabel = ordered.mapNotNull { searchQualityLabel(it.second.vod) }
                .maxByOrNull { searchQualityRank(it) },
            titleRank = searchTitleRank(keyword, primary.vod.vodName),
        )
    }
    return when (sort) {
        SearchAggregateSort.RELEVANCE -> hits.sortedWith(
            compareBy<AggregatedSearchHit>({ it.titleRank }, { -it.sourceCount },
                { -it.maxEpisodes }, { it.primary.vod.vodName }))
        SearchAggregateSort.EPISODES -> hits.sortedWith(
            compareBy<AggregatedSearchHit>({ it.titleRank }, { -it.maxEpisodes },
                { -it.sourceCount }, { it.primary.vod.vodName }))
        SearchAggregateSort.UPDATED -> hits.sortedWith(
            compareBy<AggregatedSearchHit>({ it.titleRank },
                { -it.variants.maxOf { v -> searchUpdatedValue(v.second.vod) } },
                { -it.maxEpisodes }, { it.primary.vod.vodName }))
    }
}

/** 每源状态汇总：成功（有结果）/ 无结果 / 失败 / 搜索中，均为真实计数。 */
internal data class SearchSourceStatusSummary(
    val withResults: Int, val empty: Int, val failed: Int, val loading: Int,
)

internal fun searchSourceStatusSummary(groups: List<SourceSearchGroup>): SearchSourceStatusSummary =
    SearchSourceStatusSummary(
        withResults = groups.count { it.items.isNotEmpty() },
        empty = groups.count { !it.loading && it.error == null && it.items.isEmpty() },
        failed = groups.count { !it.loading && it.error != null && it.items.isEmpty() },
        loading = groups.count { it.loading },
    )

/**
 * 最佳匹配拆分（大升级骨架）：相关度排序且未本地筛选时，首条升为整宽横卡，
 * 其余进网格；换排序/筛选时不强推「最佳」，避免把集数最多误标成最佳匹配。
 * 只有 1 条时不拆（横卡与网格同内容，拆了只剩空网格）。
 */
internal fun bestMatchSplit(
    hits: List<AggregatedSearchHit>,
    sort: SearchAggregateSort,
    filtering: Boolean,
): Pair<AggregatedSearchHit?, List<AggregatedSearchHit>> =
    if (sort == SearchAggregateSort.RELEVANCE && !filtering && hits.size >= 2 &&
        hits.first().titleRank <= 2)
        hits.first() to hits.drop(1)
    else null to hits

/** 搜索匹配方式：模糊=全部结果；精确=只留标题精确/前缀命中（真实过滤，非假按钮）。 */
internal enum class SearchMatchMode(val label: String) {
    FUZZY("模糊"), EXACT("精确");
    fun toggled(): SearchMatchMode = if (this == FUZZY) EXACT else FUZZY
}

internal fun filterSearchMatchMode(
    hits: List<AggregatedSearchHit>,
    mode: SearchMatchMode,
): List<AggregatedSearchHit> = when (mode) {
    SearchMatchMode.FUZZY -> hits
    SearchMatchMode.EXACT -> hits.filter { it.titleRank <= 1 }
}

/**
 * 左侧搜索源竖栏宽度：紧凑但源名可读。
 * 独立搜索页（always）左栏恒显示——单源、搜中还没出组也摆「全部+各源」，
 * 不再因 groupCount<=1 整栏消失（哥哥真机：左边显示站源没有）。
 * 播放器内嵌窄窗不摆左栏避免挤结果。
 */
internal object SearchSourceRailSpec {
    const val RAIL_WIDTH_DP = 136
    const val MIN_CONTAINER_DP = 340
    fun showRail(containerWidthDp: Int, groupCount: Int, always: Boolean = false): Boolean =
        if (always) true else groupCount >= 1 && containerWidthDp >= MIN_CONTAINER_DP
}
