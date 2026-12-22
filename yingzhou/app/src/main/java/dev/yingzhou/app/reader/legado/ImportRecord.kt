package dev.yingzhou.app.reader.legado

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import dev.yingzhou.app.ui.player.SearchSource
import java.security.MessageDigest

internal const val IMPORT_BYTES = 8 * 1024 * 1024
internal const val IMPORT_COUNT = 3000
internal const val IMPORT_LIMIT = "书源 JSON 超过 8 MiB，请分批导入"

private fun String.sha256(): String {
    val bytes = MessageDigest.getInstance("SHA-256").digest(toByteArray())
    val hex = "0123456789abcdef"
    return buildString(64) { for (b in bytes) { append(hex[(b.toInt() ushr 4) and 15]); append(hex[b.toInt() and 15]) } }
}

private fun JsonObject.text(name: String): String = get(name)?.takeIf {
    it.isJsonPrimitive && it.asJsonPrimitive.isString
}?.asString.orEmpty()

internal data class ImportRecord private constructor(
    val source: SearchSource, val json: String, val url: String, val group: String,
    val type: String, val compatibility: String, val comment: String,
    val hasLogin: Boolean = false,
    val exploreEnabled: Boolean = true,
    val exploreDeclared: Boolean = false,
    /** Manager sort keys from the source definition; respondTime null = unmeasured. */
    val weight: Int = 0,
    val respondTimeMs: Int? = null,
    val customOrder: Int = 0,
    /** 定义 JSON 的 enabled 声明；false=导入即停用（与 prefs disabled 同步镜像）。 */
    val enabled: Boolean = true,
) {
    val host: String get() = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
    fun modified(name: String?, group: String?): ImportRecord {
        if ((name == null || name == source.name) && (group == null || group == this.group)) return this
        val obj = JsonParser.parseString(json).asJsonObject
        if (name != null) obj.addProperty("bookSourceName", name)
        if (group != null) obj.addProperty("bookSourceGroup", group)
        return from(obj)
    }

    companion object {
        fun from(obj: JsonObject): ImportRecord {
            val name = obj.text("bookSourceName").trim()
            val url = obj.text("bookSourceUrl").trim()
            val group = obj.text("bookSourceGroup").trim()
            require(name.length in 1..256 && '\n' !in name) { "缺少有效的书源名称（bookSourceName）" }
            require(url.length in 1..4096 && url.none { it.isISOControl() }) { "缺少有效的书源地址（bookSourceUrl）" }
            require(group.length <= 512) { "书源分组过长" }
            val json = obj.toString()
            val js = obj.text("jsLib")
            val v31 = url == "https://fanqienovel.com/wuliao-legado-independent" && "FQ22_NAV" in js
            val note = when {
                v31 -> "番茄 V31 · 专用适配"
                js.isNotBlank() || json.contains("@js:", true) || json.contains("<js>", true) ||
                    obj.text("loginCheckJs").isNotBlank() || json.contains("java.") -> "含 JS · 部分功能可能不可用"
                else -> "基础规则"
            }
            val snapshot = RecommendationSnapshot(sourceId = "legado:" + url.sha256(), pythonPath = "",
                extend = json.sha256().take(16) + "|" + name, kind = "LEGADO", site = null)
            val source = SearchSource(snapshot, name, "legado", group.ifBlank { "书源" },
                searchable = v31 || obj.text("searchUrl").isNotBlank())
            val sourceType = ReadingMediaTypes.sourceType(obj.get("bookSourceType"))
                ?: throw IllegalArgumentException("未知书源类型（bookSourceType）；支持 Archive 0文字、1音频、2图片、3下载、4视频")
            val type = ReadingMediaTypes.sourceLabel(sourceType)!!
            val compatibility = if (sourceType == "3") "$note · 下载源，文件阅读尚未适配" else note
            fun intField(name: String): Int? = obj.get(name)?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isNumber
            }?.let { runCatching { it.asInt }.getOrNull() }
                ?: obj.text(name).trim().toIntOrNull()
            // loginUi is authored as a JSON array as often as a string; a
            // text-only check hid the login entry for array-only sources.
            fun declared(name: String): Boolean {
                val node = obj.get(name) ?: return false
                return when {
                    node.isJsonArray -> node.asJsonArray.size() > 0
                    node.isJsonObject -> node.asJsonObject.size() > 0
                    else -> obj.text(name).isNotBlank()
                }
            }
            return ImportRecord(source, json, url, group, type, compatibility, obj.text("bookSourceComment").take(1500),
                hasLogin = listOf("loginUrl", "loginUi", "loginCheckJs").any { declared(it) },
                exploreEnabled = obj.get("enabledExplore")?.takeIf {
                    it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
                }?.asBoolean ?: true,
                exploreDeclared = obj.text("exploreUrl").isNotBlank(),
                weight = intField("weight") ?: 0,
                respondTimeMs = intField("respondTime")?.takeIf { it > 0 },
                customOrder = intField("customOrder") ?: 0,
                enabled = SourceCapability.declaredEnabled(json))
        }
    }
}

internal class ImportBatch(val rows: List<ImportRecord>, val duplicates: Int, val unsupported: Int)

/** Parse one source at a time, keeping unknown properties, numbers, nulls and JS as data. */
internal fun parseReadingJson(input: String): ImportBatch {
    require(input.length <= IMPORT_BYTES && input.encodeToByteArray(throwOnInvalidSequence = true).size <= IMPORT_BYTES) { IMPORT_LIMIT }
    val rawText = input.trimStart { it.isWhitespace() || it == '\uFEFF' }
    require(rawText.startsWith('{') || rawText.startsWith('[')) { "请提供阅读书源 JSON 对象或数组，不能是网页或脚本" }
    // 书源合集常带 // 注释与尾逗号：严格解析前先按配置层口径清洗
    // （字符串感知，不动规则里的 URL/正则）；清洗失败回退原文，
    // 由严格解析给出原有报错。重复字段等结构校验不受影响。
    val text = runCatching {
        dev.yingzhou.app.subscription.SubscriptionDocument.clean(rawText)
    }.getOrDefault(rawText)
    val reader = JsonReader(text.reader()).apply { strictness = Strictness.STRICT }
    val rows = linkedMapOf<String, ImportRecord>()
    var count = 0
    var skipped = 0
    val unknownTypes = linkedSetOf<String>()
    var nodes = 0
    fun element(depth: Int): JsonElement {
        require(depth <= 40 && ++nodes <= 180_000) { "JSON 结构过深或过大，请分批导入" }
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    require(!has(key)) { "JSON 含重复字段，请检查书源" }
                    add(key, element(depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().apply {
                reader.beginArray()
                while (reader.hasNext()) add(element(depth + 1))
                reader.endArray()
            }
            else -> JsonParser.parseReader(reader)
        }
    }
    fun next() {
        require(++count <= IMPORT_COUNT) { "每批最多导入 $IMPORT_COUNT 个书源" }
        require(reader.peek() == JsonToken.BEGIN_OBJECT) { "第 $count 项不是书源对象" }
        val obj = element(0).asJsonObject
        val type = obj.get("bookSourceType")
        if (ReadingMediaTypes.sourceType(type) == null) {
            skipped++
            val value = if (type?.isJsonPrimitive == true) type.asString.take(24).filter { !it.isISOControl() } else "非标量"
            if (unknownTypes.size < 8) unknownTypes.add("第${count}项=$value")
            return
        }
        val row = ImportRecord.from(obj)
        rows[row.source.id] = row
    }
    try {
        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
            reader.beginArray()
            while (reader.hasNext()) next()
            reader.endArray()
        } else next()
        require(reader.peek() == JsonToken.END_DOCUMENT) { "JSON 结尾还有多余内容" }
    } catch (e: IllegalArgumentException) {
        throw e
    } catch (e: Exception) {
        throw IllegalArgumentException("书源 JSON 格式错误或内容不完整（第 ${count.coerceAtLeast(1)} 项）", e)
    }
    // The current preview has no per-type diagnostics slot. Fail clearly instead of silently
    // dropping unknown definitions or presenting them as text; no source has been persisted yet.
    require(skipped == 0) { "发现 $skipped 个未知书源类型（${unknownTypes.joinToString("、")}）；支持 Archive 0文字、1音频、2图片、3下载、4视频。请修正后重新导入" }
    require(rows.isNotEmpty()) { "未找到可导入的 Archive 书源（类型 0、1、2、3、4）" }
    return ImportBatch(rows.values.toList(), count - rows.size, 0)
}
