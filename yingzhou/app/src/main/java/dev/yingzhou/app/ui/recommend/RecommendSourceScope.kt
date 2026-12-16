package dev.yingzhou.app.ui.recommend

import dev.yingzhou.app.ui.player.SearchSource

/**
 * 推荐页「找播放源」范围：用户自由决定搜多大圈。
 * 默认目前使用的接口（快、结果相关）；全部接口最全但最慢，排在最后由用户主动选。
 */
internal enum class RecommendSourceScope(val label: String, val hint: String) {
    CURRENT_INTERFACE("目前使用的接口", "只搜当前接口的全部站源"),
    SINGLE_SOURCE("单个站源", "只搜一个站源"),
    SELECTED_INTERFACES("自由选择接口", "勾选几个接口，搜它们的全部站源"),
    SELECTED_SOURCES("自由选择站源", "跨接口勾选任意站源"),
    ALL_INTERFACES("全部接口", "搜所有已导入接口的全部站源"),
}

internal data class RecommendInterfaceSummary(
    val groupId: String, val groupName: String, val sourceCount: Int, val isCurrent: Boolean,
)

/** 可搜索站源（已过滤阅读/漫画/停用等），目录与选择器共用同一口径。 */
internal fun recommendEligibleSources(catalog: List<SearchSource>, quickOnly: Boolean): List<SearchSource> =
    discoverPlaybackSources(catalog).filter { !quickOnly || it.quickSearch }

internal fun recommendInterfaces(catalog: List<SearchSource>, currentGroupId: String,
                                 quickOnly: Boolean = false): List<RecommendInterfaceSummary> =
    recommendEligibleSources(catalog, quickOnly).groupBy { it.groupId }
        .map { (groupId, entries) -> RecommendInterfaceSummary(
            groupId, entries.first().groupName, entries.size, groupId == currentGroupId) }
        .sortedWith(compareByDescending<RecommendInterfaceSummary> { it.isCurrent }
            .thenByDescending { it.sourceCount }.thenBy { it.groupName })

/** 快源优先：CMS/T4 是纯 HTTP 先跑，JAR/Python 重活后跑；当前站源永远第一个。 */
internal fun recommendSourceSpeedRank(source: SearchSource): Int = when (source.snapshot.kind) {
    "CMS" -> 0; "T4" -> 1; "JAR" -> 2; "PYTHON" -> 3; else -> 4
}

internal fun selectRecommendSources(
    catalog: List<SearchSource>,
    currentGroupId: String,
    currentSourceId: String,
    scope: RecommendSourceScope,
    selectedGroupIds: Set<String>,
    selectedSourceIds: Set<String>,
    singleSourceId: String,
    quickOnly: Boolean,
): List<SearchSource> {
    val eligible = recommendEligibleSources(catalog, quickOnly)
    val picked = when (scope) {
        RecommendSourceScope.CURRENT_INTERFACE -> eligible.filter { it.groupId == currentGroupId }
            .ifEmpty { eligible.filter { it.id == currentSourceId } }
        RecommendSourceScope.SINGLE_SOURCE -> eligible.filter {
            it.id == singleSourceId.ifBlank { currentSourceId } }
        RecommendSourceScope.SELECTED_INTERFACES -> eligible.filter { it.groupId in selectedGroupIds }
        RecommendSourceScope.SELECTED_SOURCES -> eligible.filter { it.id in selectedSourceIds }
        RecommendSourceScope.ALL_INTERFACES -> eligible
    }
    return picked.sortedWith(compareByDescending<SearchSource> { it.id == currentSourceId }
        .thenBy { recommendSourceSpeedRank(it) })
}

/** 范围一句话摘要，详情页找源按钮上方常驻显示。 */
internal fun recommendScopeSummary(
    scope: RecommendSourceScope, catalog: List<SearchSource>, currentGroupId: String,
    currentSourceId: String, selectedGroupIds: Set<String>, selectedSourceIds: Set<String>,
    singleSourceId: String, quickOnly: Boolean,
): String {
    if (catalog.isEmpty()) return scope.hint
    val count = selectRecommendSources(catalog, currentGroupId, currentSourceId, scope,
        selectedGroupIds, selectedSourceIds, singleSourceId, quickOnly).size
    val interfaces = recommendInterfaces(catalog, currentGroupId, quickOnly)
    return when (scope) {
        RecommendSourceScope.CURRENT_INTERFACE ->
            "当前接口「${interfaces.firstOrNull { it.isCurrent }?.groupName ?: "本地源"}」· $count 个站源"
        RecommendSourceScope.SINGLE_SOURCE ->
            "站源「${catalog.firstOrNull { it.id == singleSourceId.ifBlank { currentSourceId } }?.name ?: "未选"}」"
        RecommendSourceScope.SELECTED_INTERFACES ->
            "已选 ${selectedGroupIds.size} 个接口 · $count 个站源"
        RecommendSourceScope.SELECTED_SOURCES -> "已选 $count 个站源"
        RecommendSourceScope.ALL_INTERFACES -> "全部 ${interfaces.size} 个接口 · $count 个站源"
    }
}
