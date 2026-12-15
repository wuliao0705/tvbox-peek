package dev.yingzhou.app.ui.selection

/** Compact only a complete numeric episode label; never truncate or renumber a title. */
internal fun episodeDisplayLabel(name: String, unit: String): String {
    val title = name.trim()
    if (unit.isBlank()) return title
    val pattern = Regex("^(?:第\\s*)?([0-9]+)\\s*${Regex.escape(unit)}$")
    return pattern.matchEntire(title)?.groupValues?.get(1) ?: title
}
