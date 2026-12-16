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

/** Pure-symbol / empty names ("——", "···") are separators, never categories. */
internal fun isSymbolOnlyName(raw: String): Boolean = raw.none { it.isLetterOrDigit() }
internal fun filterCaption(raw: String): String {
    val text = raw.trim { it in ornaments || it.isWhitespace() }
    // Remove a decorative pictogram before a rule, without splitting compound emoji in real names.
    val offset = text.indexOfFirst { it == '─' || it == '━' }
    val body = if (offset in 1..8 && text.take(offset).none { it.isLetterOrDigit() }) text.drop(offset) else text
    // A pure-ornament heading ("——") has no caption; callers must not show it.
    return body.trim { it in ornaments || it.isWhitespace() }
        .takeUnless { isSymbolOnlyName(it) }.orEmpty()
}

internal fun discoveryFilters(widgets: List<DiscoverItem>, classes: List<VodClass>): DiscoveryFilters {
    val inline = widgets.filter { it.type in inlineTypes && !isSymbolOnlyName(it.label) }
    val facets = arrayListOf<DiscoveryFacet>()
    var label = "分类"
    var tags = arrayListOf<DiscoverItem>()
    fun finish() {
        if (tags.isNotEmpty()) facets += DiscoveryFacet(label, tags.distinctBy { it.id })
        tags = arrayListOf()
    }
    for (row in widgets) when {
        // Separator headings ("——") do not start a facet; entries stay in the
        // current one instead of spawning placeholder facets in A^Z / 浏览.
        row.heading -> filterCaption(row.label).takeIf { it.isNotBlank() }
            ?.let { finish(); label = it }
        row.type in inlineTypes -> Unit
        row.interactive && !isSymbolOnlyName(row.label) -> tags.add(row)
    }
    finish()
    if (facets.none { facet -> facet.entries.any { it.url.isNotBlank() } } && classes.isNotEmpty()) {
        classes.filter { !isSymbolOnlyName(it.typeName) }.distinctBy { it.typeId }
            .groupBy { filterCaption(it.section).ifBlank { "分类" } }
            .forEach { (section, choices) ->
                facets += DiscoveryFacet(section, choices.map {
                    DiscoverItem(it.typeId, it.typeName.trim(), url = it.typeId)
                })
            }
    }
    return DiscoveryFilters(inline, facets)
}
