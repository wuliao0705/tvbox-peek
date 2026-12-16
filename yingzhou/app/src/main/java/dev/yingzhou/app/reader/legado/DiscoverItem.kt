package dev.yingzhou.app.reader.legado

import org.json.JSONArray
import org.json.JSONObject

/** Source-generated widgets remain inert data until an explicit UI action. */
data class DiscoverItem(val id: String, val title: String, val url: String = "", val type: String = "",
    val action: String = "", val choices: List<String> = emptyList(), val default: String = "",
    val width: Float = .25f, val wrapBefore: Boolean = false, val raw: String = "", val displayTitle: String = "") {
    val label: String get() = displayTitle.ifBlank { title }
    val initial: String get() = default.ifBlank { choices.firstOrNull().orEmpty() }
    val heading: Boolean get() {
        // A label can introduce a group only when it cannot navigate or dispatch an action.
        if (url.isNotBlank() || action.isNotBlank() || interactive) return false
        val text = label.trim()
        if (text.isBlank() || text.equals("null", true)) return false
        val style = runCatching { JSONObject(raw).optJSONObject("style") }.getOrNull()
        val basis = style?.optDouble("layout_flexBasisPercent", -1.0)
            ?: if (raw.isBlank()) width.toDouble() else -1.0
        val full = basis >= .95 || (basis < 0 && (style?.optDouble("layout_flexGrow", 0.0) ?: 0.0) >= 1.0)
        val decoration = text.count { it in "◎●○◆◇=-" } >= 2 || text.endsWith("分类") ||
            text.endsWith("排行") || text.endsWith("排行榜")
        return full || (type != "toggle" && decoration)
    }
    val interactive: Boolean get() = url.isNotBlank() || action.isNotBlank() || type in setOf("select", "toggle", "text", "password", "button")
    companion object {
        /** "——"/"···"/blank separator labels carry no category or heading. */
        fun symbolOnly(value: String): Boolean {
            val text = value.trim()
            return text.isEmpty() || text.equals("null", true) || text.none { it.isLetterOrDigit() }
        }
        /**
         * Tolerant menu decoding: a structure mismatch must degrade to the rows
         * that do parse instead of an empty discovery page. Object rows keep
         * their original order and cat:N ordinals (the runtime resolves a
         * category by that ordinal); salvaged string rows never claim one.
         */
        fun parse(text: String): List<DiscoverItem> = runCatching {
            val out = ArrayList<DiscoverItem>()
            var link = 0
            fun firstString(row: JSONObject, vararg keys: String): String =
                keys.firstNotNullOfOrNull { key ->
                    row.optString(key).trim().takeUnless { it.isBlank() || it == "null" }
                }.orEmpty()
            fun append(array: JSONArray, depth: Int) {
                if (depth > 12) return
                for (i in 0 until array.length()) {
                    if (out.size > 10_000) return
                    val rawRow = array.opt(i)
                    if (rawRow is String) {
                        // "标题::url" line rows from plain-text exploreUrl shapes.
                        val parts = rawRow.split(Regex("(?:::|：：|:：|：:)"), limit = 2)
                        val title = parts[0].trim().take(600)
                        if (!symbolOnly(title)) out += DiscoverItem("control:${out.size}", title,
                            parts.getOrNull(1)?.trim().orEmpty(), width = 1f)
                        continue
                    }
                    val row = rawRow as? JSONObject ?: continue
                    val title = firstString(row, "title", "name", "label", "text").take(600)
                    val url = firstString(row, "url", "href", "link")
                    // cat:N ordinal counts every linked row even when the row
                    // itself is a symbol separator we drop from display.
                    val id = if (url.isNotBlank()) "cat:${link++}" else "control:${out.size}"
                    val chars = row.optJSONArray("chars") ?: row.optJSONArray("choices")
                        ?: row.optJSONArray("options") ?: JSONArray()
                    val style = row.optJSONObject("style") ?: JSONObject()
                    val label = row.optString("displayTitle").ifBlank { title }
                    val control = row.optString("type") in setOf("select", "toggle", "text", "password") ||
                        row.optString("action").isNotBlank()
                    if (!control && symbolOnly(label)) {
                        (row.optJSONArray("items") ?: row.optJSONArray("children")
                            ?: row.optJSONArray("data"))?.let { append(it, depth + 1) }
                        continue
                    }
                    out += DiscoverItem(id, title, url, row.optString("type"), row.optString("action"),
                        (0 until minOf(chars.length(), 5000)).map { chars.optString(it) }, row.optString("default", chars.optString(0)),
                        style.optDouble("layout_flexBasisPercent", if (url.isBlank()) 1.0 else .25).toFloat().let {
                            if (it.isFinite()) it.coerceIn(.16f, 1f) else .25f
                        }, style.optBoolean("layout_wrapBefore"), row.toString(),
                        row.optString("displayTitle"))
                    (row.optJSONArray("items") ?: row.optJSONArray("children")
                        ?: row.optJSONArray("data"))?.let { append(it, depth + 1) }
                }
            }
            val trimmed = text.trim()
            when {
                trimmed.startsWith("[") -> append(JSONArray(trimmed), 0)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    val nested = listOf("items", "data", "list", "exploreItems", "children")
                        .firstNotNullOfOrNull { root.optJSONArray(it) }
                    if (nested != null) append(nested, 0) else append(JSONArray().put(root), 0)
                }
                trimmed.isNotEmpty() -> append(JSONArray().apply {
                    trimmed.split('\n').forEach { line -> if (line.isNotBlank()) put(line.trim()) }
                }, 0)
            }
            out
        }.getOrDefault(emptyList())
    }
}
