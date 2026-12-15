package dev.yingzhou.app.reader.legado.account

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Login entry planning only; execution still uses the sandboxed production rule engine. */
internal object SourceLoginRules {
    // Same exact source discriminator as ImportRecord. Never derive this destination from JS.
    fun fanqieHome(definition: JSONObject): String? =
        if (definition.optString("bookSourceUrl").trim() == "https://fanqienovel.com/wuliao-legado-independent" &&
            "FQ22_NAV" in definition.optString("jsLib")) "https://fanqienovel.com/" else null

    fun canOpen(sourceId: String, page: ReadingPage?): Boolean =
        page == null || (page.sourceId == sourceId && page.html.isNotBlank())

    data class ReadVersion(val action: Long, val revision: Long, val pageId: Long?) {
        fun current(action: Long, revision: Long, pageId: Long?, busy: Boolean): Boolean =
            !busy && this.action == action && this.revision == revision && this.pageId == pageId
    }

    private fun code(value: String): String = value.trim().let {
        when {
            it.startsWith("@js:") -> it.substring(4)
            it.startsWith("<js>") && it.endsWith("</js>") -> it.substring(4, it.length - 5)
            else -> it
        }
    }
    fun url(value: String, base: String): String? {
        val entry = value.trim()
        val target = entry.toHttpUrlOrNull() ?: if (entry.startsWith("/") || entry.startsWith("./") || entry.startsWith("../"))
            base.toHttpUrlOrNull()?.resolve(entry) else null
        return target?.takeIf { it.username.isEmpty() && it.password.isEmpty() }?.toString()
    }
    fun script(entry: String): String = "var __yzLoginEntry = eval(" + JSONObject.quote(code(entry)) + ");\n" +
        "if (typeof login === 'function') { login(); } else { __yzLoginEntry; }"
    fun withoutEntry(definition: JSONObject): String = JSONObject(definition.toString()).put("loginUrl", "").toString()
}
