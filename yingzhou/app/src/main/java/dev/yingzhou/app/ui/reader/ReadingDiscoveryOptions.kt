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
internal data class DiscoveryChoice(val value: String, val label: String, val category: String)
internal data class DiscoveryRow(val title: String, val selected: String?, val choices: List<DiscoveryChoice>)

internal fun discoveryRows(classes: List<VodClass>, category: String): List<DiscoveryRow> = buildList {
    var branch = classes
    val active = classes.firstOrNull { it.typeId == category }
    fun level(title: String, field: (VodClass) -> String) {
        val choices = branch.distinctBy(field)
        val value = active?.let(field)
        if (choices.size > 1 || choices.any { field(it).isNotBlank() }) {
            add(DiscoveryRow(title, value, choices.map {
                DiscoveryChoice(field(it), field(it).ifBlank { "其他" }, it.typeId)
            }))
        }
        if (value != null) branch = branch.filter { field(it) == value }
    }
    level("区块", VodClass::block)
    level("频道", VodClass::channel)
    level("分组", VodClass::section)
    if (branch.isNotEmpty()) add(DiscoveryRow("分类", active?.typeId, branch.map {
        DiscoveryChoice(it.typeId, it.typeName.ifBlank { it.typeId }, it.typeId)
    }))
}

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
