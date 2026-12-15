package dev.yingzhou.app.reader.legado.account

import org.json.JSONObject

/** Account-store helpers kept small and pure so credential cleanup has a JVM regression test. */
internal object SourceLoginInfo {
    fun hasSaved(json: String): Boolean = JSONObject(json.ifBlank { "{}" }).length() > 0
    fun clear(root: JSONObject) { root.optJSONObject("values")?.remove("__loginInfo") }
}
