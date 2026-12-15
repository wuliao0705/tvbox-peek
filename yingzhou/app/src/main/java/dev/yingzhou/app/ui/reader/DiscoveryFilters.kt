package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.reader.legado.DiscoverItem
import dev.yingzhou.app.data.VodClass

/** One source may independently declare value selectors and an A/Z filter over tag rows. */
internal data class DiscoveryFacet(val title: String, val entries: List<DiscoverItem>) {
    fun target(previousUrl: String?): DiscoverItem? = entries.firstOrNull { it.url.isNotBlank() && it.url == previousUrl }
        ?: entries.firstOrNull { it.url.isNotBlank() && (it.action.isBlank() || it.type in setOf("", "url")) }
}
internal data class DiscoveryFilters(val inline: List<DiscoverItem>, val facets: List<DiscoveryFacet>) {
    val hasAz get() = facets.size > 1
    fun activeIndex(category: String, override: Int? = null): Int = override?.takeIf { it in facets.indices }
        ?: facets.indexOfFirst { it.entries.any { item -> item.id == category } }.coerceAtLeast(0)
}

private val inlineTypes = setOf("select", "toggle", "text", "password")
private val ornaments = " ━─－=—-✦●○◆◇★☆·•░▒▌|「」【】\t\n"
internal fun filterCaption(raw: String): String {
    val text = raw.trim { it in ornaments || it.isWhitespace() }
    // Remove a decorative pictogram before a rule, without splitting compound emoji in real names.
    val offset = text.indexOfFirst { it == '─' || it == '━' }
    val body = if (offset in 1..8 && text.take(offset).none { it.isLetterOrDigit() }) text.drop(offset) else text
    return body.trim { it in ornaments || it.isWhitespace() }.ifEmpty { raw.trim() }
}

internal fun discoveryFilters(widgets: List<DiscoverItem>, classes: List<VodClass>): DiscoveryFilters {
    val inline = widgets.filter { it.type in inlineTypes && it.label.isNotBlank() }
    val facets = arrayListOf<DiscoveryFacet>()
    var label = "分类"
    var tags = arrayListOf<DiscoverItem>()
    fun finish() {
        if (tags.isNotEmpty()) facets += DiscoveryFacet(label, tags.toList())
        tags = arrayListOf()
    }
    for (row in widgets) when {
        row.heading -> { finish(); label = filterCaption(row.label) }
        row.type in inlineTypes -> Unit
        row.interactive && row.label.isNotBlank() -> tags.add(row)
    }
    finish()
    if (facets.none { facet -> facet.entries.any { it.url.isNotBlank() } } && classes.isNotEmpty()) {
        classes.distinctBy { it.typeId }.groupBy { it.section }.forEach { (section, choices) ->
            facets += DiscoveryFacet(section.ifBlank { "分类" }, choices.map {
                DiscoverItem(it.typeId, it.typeName.ifBlank { it.typeId }, url = it.typeId)
            })
        }
    }
    return DiscoveryFilters(inline, facets)
}
