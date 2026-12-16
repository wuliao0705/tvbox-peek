package dev.yingzhou.app.reader

/**
 * 搜索范围三态纯规则（学 Archive 思路、独立重写）：
 * 全部启用源 / 分组多选 / 单源。单源是临时态、永不持久化；
 * 分组失效（被删、改名、无启用可搜源）时剔除，剔空回退全部启用源。
 * UI 只读这里的结论，不自行拼范围。
 */

/** 范围判定所需的最小书源事实；与具体目录模型解耦，便于单测。 */
data class SearchSourceInfo(
    val id: String,
    val name: String,
    val groups: Set<String> = emptySet(),
    val searchable: Boolean = true,
    val enabled: Boolean = true,
) {
    val usable: Boolean get() = enabled && searchable && id.isNotBlank()
}

sealed interface SearchScope {
    /** 全部启用且可搜的源。 */
    data object All : SearchScope

    /** 分组多选：命中任一所选分组的启用可搜源（并集）。 */
    data class Groups(val names: Set<String>) : SearchScope

    /** 单源临时搜索：不写持久化，离开搜索页即失效、恢复上次持久范围。 */
    data class Single(val sourceId: String) : SearchScope
}

/** 一次多源搜索最多派发的源数；超出截断并在 UI 明示，避免上百 JS 源同时跑。 */
const val MAX_SEARCH_SOURCES = 80

/** bookSourceGroup 可逗号分隔多组；其余目录的 groupName 同样按此拆。 */
fun parseSourceGroups(groupName: String): Set<String> =
    groupName.split(',', '，', ';', '；', '、', '|')
        .map { it.trim() }.filter { it.isNotEmpty() }.toSet()

/** 可选分组及其中启用可搜源数量，按数量降序、名称升序稳定排序。 */
fun availableSearchGroups(sources: List<SearchSourceInfo>): List<Pair<String, Int>> {
    val counts = linkedMapOf<String, Int>()
    for (source in sources) if (source.usable) {
        for (group in source.groups) counts[group] = (counts[group] ?: 0) + 1
    }
    return counts.entries.map { it.key to it.value }
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
}

/**
 * 目录就绪后校正范围：失效分组剔除、剔空回退 [SearchScope.All]；
 * 单源已删/禁用/不可搜同样回退全部。目录未就绪（[catalogReady]=false）
 * 时原样返回，绝不因空目录把持久分组误清。
 */
fun sanitizeSearchScope(scope: SearchScope, sources: List<SearchSourceInfo>, catalogReady: Boolean): SearchScope {
    if (!catalogReady) return scope
    return when (scope) {
        SearchScope.All -> scope
        is SearchScope.Groups -> {
            val alive = availableSearchGroups(sources).mapTo(hashSetOf()) { it.first }
            val kept = scope.names.intersect(alive)
            if (kept.isEmpty()) SearchScope.All else SearchScope.Groups(kept)
        }
        is SearchScope.Single ->
            if (sources.any { it.id == scope.sourceId && it.usable }) scope else SearchScope.All
    }
}

data class ResolvedSearchScope(
    /** 实际派发的源 id（目录序、去重、已截断到 [MAX_SEARCH_SOURCES]）。 */
    val sourceIds: List<String>,
    /** 截断前命中的启用可搜源总数。 */
    val matched: Int,
) {
    val truncated: Boolean get() = matched > sourceIds.size
}

/** 把范围解析成实际要搜的源：只含启用且可搜者，目录序稳定。 */
fun resolveSearchScope(scope: SearchScope, sources: List<SearchSourceInfo>): ResolvedSearchScope {
    val usable = sources.filter { it.usable }.distinctBy { it.id }
    val matched = when (scope) {
        SearchScope.All -> usable
        is SearchScope.Groups ->
            if (scope.names.isEmpty()) usable
            else usable.filter { source -> source.groups.any { it in scope.names } }
        is SearchScope.Single -> usable.filter { it.id == scope.sourceId }
    }
    return ResolvedSearchScope(matched.take(MAX_SEARCH_SOURCES).map { it.id }, matched.size)
}

/**
 * 持久化编码。单源返回 null＝不落盘（调用方保留旧值，下次进入恢复旧范围）；
 * 分组名以控制符分隔，避免与组名内标点冲突。
 */
fun encodePersistedSearchScope(scope: SearchScope): String? = when (scope) {
    SearchScope.All -> "all"
    is SearchScope.Groups ->
        if (scope.names.isEmpty()) "all"
        else "groups:" + scope.names.sorted().joinToString("\u0001")
    is SearchScope.Single -> null
}

/** 解码持久范围；缺失/损坏/空分组一律回退全部启用源。单源从不落盘，解不出单源。 */
fun decodePersistedSearchScope(raw: String?): SearchScope {
    val text = raw?.trim().orEmpty()
    if (!text.startsWith("groups:")) return SearchScope.All
    val names = text.removePrefix("groups:").split('\u0001')
        .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    return if (names.isEmpty()) SearchScope.All else SearchScope.Groups(names)
}

/** 范围按钮文案：带实际源数，用户点之前就知道要搜多少源。 */
fun searchScopeLabel(scope: SearchScope, sources: List<SearchSourceInfo>): String {
    val resolved = resolveSearchScope(scope, sources)
    return when (scope) {
        SearchScope.All -> "全部启用源 · ${resolved.matched}"
        is SearchScope.Groups -> {
            val names = scope.names.sorted()
            val head = if (names.size <= 2) names.joinToString("、") else "${names.first()} 等 ${names.size} 组"
            "$head · ${resolved.matched} 源"
        }
        is SearchScope.Single ->
            sources.firstOrNull { it.id == scope.sourceId }?.name?.takeIf { it.isNotBlank() }
                ?.let { "单源 · $it" } ?: "单源"
    }
}
