package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.data.VodFilter
import dev.yingzhou.app.reader.ReadingSourceSettings
import dev.yingzhou.app.ui.player.SearchSource

internal fun ReadingSourceSettings.enabledSources(sources: List<SearchSource>): List<SearchSource> {
    val positions = order.withIndex().associate { it.value to it.index }
    return sources.filterNot { it.id in disabled }.sortedBy { positions[it.id] ?: Int.MAX_VALUE }
}

// Each parent chip navigates to a real leaf. Empty labels are valid groups alongside named ones.
// Keep wire strings (including "", "0" and "-1") untouched. Merge repeated keys in source order.
internal fun List<VodFilter>.discoveryDimensions(): List<VodFilter> =
    filter { it.key.isNotBlank() }.groupBy { it.key }.values.mapNotNull { group ->
        val values = group.flatMap { it.values }.distinctBy(FilterOption::value)
        if (values.isEmpty()) null else group.first().copy(values = values)
    }

internal fun List<VodFilter>.validSelections(selected: Map<String, String>): Map<String, String> =
    selected.filter { (key, value) -> any { it.key == key && it.values.any { option -> option.value == value } } }

/** Personal entries remain selectable, but are never opened automatically for a new session. */
internal fun initialDiscoveryCategory(classes: List<VodClass>): VodClass? {
    val personal = Regex("我的|个人推荐|账号|登录|同步|最近阅读")
    val diagnostic = Regex("线路体检|线路检测|连通性|延迟测试|线路测速")
    return classes.firstOrNull {
        !personal.containsMatchIn(it.typeName) && !diagnostic.containsMatchIn(it.typeName) &&
            !diagnostic.containsMatchIn(it.section)
    }
}
