package dev.yingzhou.app.data

import dev.yingzhou.app.subscription.AdapterKind
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI

enum class LocalSourceKind { PYTHON, JS, HTTP }

data class LocalSource(
    val id: String, val name: String, val kind: LocalSourceKind,
    val path: String = "", val url: String = "", val extString: String = "",
    val headerJSON: String = "{}", val createdAt: Long, val updatedAt: Long,
    val sourceKey: String, val httpKind: AdapterKind = AdapterKind.CMS_JSON,
    val scriptMeta: String = "",
) {
    val runtimeSupported: Boolean get() = kind != LocalSourceKind.JS
    val location: String get() = if (kind == LocalSourceKind.HTTP) url else path
}

/** entries is the canonical catalog order; selection and source identity never depend on its index. */
data class LocalSourceState(
    val entries: List<LocalSource> = emptyList(), val groupName: String = "我的自定义源",
    val selectedId: String = "", val loaded: Boolean = false, val error: String = "",
    /** 非阻塞警告（如单条记录损坏已隔离）：与 error 不同，不禁用增删改。 */
    val warning: String = "",
) {
    /** A complete permutation only: stale, partial, unknown and duplicate ids are rejected together. */
    fun reordered(ids: List<String>): LocalSourceState {
        val byId = entries.associateBy { it.id }
        require(ids.size == entries.size && ids.toSet().size == ids.size &&
            byId.size == entries.size && ids.all { it in byId }) {
            "站源列表已变化或排序包含重复项，请显示完整列表后重试"
        }
        return if (ids == entries.map { it.id }) this else copy(entries = ids.map { byId.getValue(it) })
    }
}

/** Blank key generates a new identity on create; update preserves the existing key. */
data class LocalSourceDraft(
    val name: String, val kind: LocalSourceKind, val url: String = "",
    val sourceKey: String = "", val extString: String = "", val headerJSON: String = "{}",
    val httpKind: AdapterKind = AdapterKind.CMS_JSON,
)

internal object LocalSourceJson {
    fun value(text: String): Any {
        LocalStrictJson(text).check()
        val reader = JSONTokener(text)
        val result = reader.nextValue()
        require(reader.nextClean() == '\u0000') { "JSON 末尾有多余内容" }
        return result
    }
    fun extend(text: String): Any = if (text.trimStart().startsWith("{") || text.trimStart().startsWith("[")) {
        value(text).also { require(it is JSONObject || it is JSONArray) { "ext JSON 无效" } }
    } else text

    fun headers(text: String): Map<String, String> {
        val obj = value(text.ifBlank { "{}" }) as? JSONObject
            ?: throw IllegalArgumentException("请求头须为 JSON 对象")
        return obj.keys().asSequence().associateWith { key ->
            require(key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+"))) { "请求头名称无效" }
            require(!key.equals("host", true)) { "请勿手动设置 Host" }
            val v = obj.get(key)
            require(v is String && '\r' !in v && '\n' !in v) { "请求头值须为不含换行的字符串" }
            v
        }
    }
    fun validate(draft: LocalSourceDraft) {
        require(draft.name.trim().isNotEmpty() && draft.name.length <= 120) { "源名须为1至120字" }
        require(draft.sourceKey.length <= 160 && draft.sourceKey.none { it.isISOControl() }) { "key 无效" }
        headers(draft.headerJSON); extend(draft.extString)
        if (draft.kind == LocalSourceKind.HTTP) {
            val uri = runCatching { URI(draft.url.trim()) }.getOrNull()
            require(uri != null && uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
                && uri.userInfo == null && uri.fragment == null) { "请输入完整 HTTP/HTTPS API 地址，不含用户名或片段" }
            require(draft.httpKind in setOf(AdapterKind.CMS_JSON, AdapterKind.T4)) { "请选择 JSON CMS 或 T4" }
        }
    }
    fun encode(record: LocalSource): JSONObject = JSONObject().apply {
        put("id", record.id); put("name", record.name); put("kind", record.kind.name)
        put("path", record.path); put("url", record.url); put("extString", record.extString)
        put("headerJSON", record.headerJSON); put("createdAt", record.createdAt)
        put("updatedAt", record.updatedAt); put("sourceKey", record.sourceKey)
        put("httpKind", record.httpKind.name); put("scriptMeta", record.scriptMeta)
    }
    fun decode(obj: JSONObject): LocalSource = LocalSource(
        id = obj.getString("id"), name = obj.getString("name"), kind = LocalSourceKind.valueOf(obj.getString("kind")),
        path = obj.optString("path"), url = obj.optString("url"), extString = obj.optString("extString"),
        headerJSON = obj.optString("headerJSON", "{}"), createdAt = obj.getLong("createdAt"),
        updatedAt = obj.getLong("updatedAt"), sourceKey = obj.getString("sourceKey"),
        httpKind = AdapterKind.valueOf(obj.optString("httpKind", "CMS_JSON")), scriptMeta = obj.optString("scriptMeta"),
    )
}
