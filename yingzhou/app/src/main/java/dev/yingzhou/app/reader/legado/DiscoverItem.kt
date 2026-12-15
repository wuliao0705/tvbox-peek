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
        fun parse(text: String): List<DiscoverItem> = runCatching {
            val out = ArrayList<DiscoverItem>()
            var link = 0
            fun append(array: JSONArray, depth: Int) {
                require(depth <= 12 && out.size <= 10_000)
                for (i in 0 until array.length()) {
                    val row = array.optJSONObject(i) ?: continue
                    val title = row.optString("title", row.optString("name")).take(600)
                    val url = row.optString("url")
                    val id = if (url.isNotBlank()) "cat:${link++}" else "control:${out.size}"
                    val chars = row.optJSONArray("chars") ?: JSONArray()
                    val style = row.optJSONObject("style") ?: JSONObject()
                    out += DiscoverItem(id, title, url, row.optString("type"), row.optString("action"),
                        (0 until minOf(chars.length(), 5000)).map { chars.optString(it) }, row.optString("default", chars.optString(0)),
                        style.optDouble("layout_flexBasisPercent", if (url.isBlank()) 1.0 else .25).toFloat().let {
                            if (it.isFinite()) it.coerceIn(.16f, 1f) else .25f
                        }, style.optBoolean("layout_wrapBefore"), row.toString(), row.optString("displayTitle"))
                    row.optJSONArray("items")?.let { append(it, depth + 1) }
                }
            }
            append(JSONArray(text), 0)
            out
        }.getOrDefault(emptyList())
    }
}
