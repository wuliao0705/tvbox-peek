package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import org.json.JSONObject
import org.json.JSONArray

/** Shared TVBox wire parser for JAR, T4 and CMS; normalizer belongs to the source instance. */
object TvBoxJson {
    private fun JSONObject.firstString(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
        optString(key).trim().takeUnless { it.isBlank() || it == "null" }
    }.orEmpty()
    /**
     * Book/video rows with structure-mismatch salvage: when the canonical
     * "list" array is absent, look in the containers other source families
     * use (data/books/items/result, or a keyed object) and accept the common
     * field aliases. Canonical payloads parse exactly as before.
     */
    private fun rows(data: JSONObject): JSONArray? {
        data.optJSONArray("list")?.let { return it }
        // list 本身是键值对象 {"list":{"id1":{...}}} 时同样打捞。
        data.optJSONObject("list")?.let { keyed ->
            val values = JSONArray()
            keyed.keys().forEach { name -> keyed.optJSONObject(name)?.let { values.put(it) } }
            if (values.length() > 0) return values
        }
        for (key in listOf("data", "books", "items", "result", "results", "rows", "vod", "videos", "list2")) {
            data.optJSONArray(key)?.let { return it }
            data.optJSONObject(key)?.let { nested ->
                rows(nested)?.let { return it }
                // Keyed-object shape: {"id1": {...}, "id2": {...}}.
                val values = JSONArray()
                nested.keys().forEach { name -> nested.optJSONObject(name)?.let { values.put(it) } }
                if (values.length() > 0) return values
            }
        }
        return null
    }
    fun list(data: JSONObject, normalize: (String) -> String = { it }): List<Vod> {
        val arr = rows(data) ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { o ->
            // id 与名字都空的行是垃圾数据，生成空白卡点进去必失败。
            if (o.firstString("vod_id", "bookUrl", "book_url", "url", "id", "href").isBlank() &&
                o.firstString("vod_name", "name", "bookName", "book_name", "title").isBlank())
                return@let null
            Vod(o.firstString("vod_id", "bookUrl", "book_url", "url", "id", "href"),
                o.firstString("vod_name", "name", "bookName", "book_name", "title"),
                normalize(o.firstString("vod_pic", "coverUrl", "cover_url", "cover", "pic", "image")),
                o.firstString("vod_remarks", "remarks", "status"),
                o.optString("vod_year"), o.optString("vod_area"),
                o.firstString("type_name", "kind", "category", "genre"),
                o.firstString("vod_content", "intro", "description", "desc", "summary"),
                o.optString("vod_play_from"), o.optString("vod_play_url"),
                o.optString("contentType", o.optString("content_type", o.optString("vod_type"))),
                o.firstString("vod_author", "author", "book_author", "vod_actor", "vod_director"),
                o.firstString("vod_latest", "lastChapter", "last_chapter_title", "latest", "last_chapter", "vod_last"),
                o.firstString("wordCount", "word_count", "word_number", "vod_words"),
                o.optJSONArray("actions")?.toString().orEmpty(), o.optString("detailHtml"),
                // 详情页字段（最小追加：命名参数，不动既有位置参数与解析行为）
                vodActor = o.firstString("vod_actor", "actor"),
                vodDirector = o.firstString("vod_director", "director"),
                vodScore = o.firstString("vod_score", "score"),
                vodDoubanScore = o.firstString("vod_douban_score", "douban_score"),
                vodBackdrop = normalize(o.firstString("vod_pic_slide", "vod_backdrop", "backdrop", "vod_pic_thumb")),
                vodLang = o.firstString("vod_lang", "lang"),
                vodDuration = o.firstString("vod_duration", "duration"),
                vodClass = o.firstString("vod_class", "class"),
                vodPicHeaders = o.optString("vod_pic_headers"),
                updateTime = o.firstString("updateTime", "vod_update_time", "update_time", "lastUpdateTime"),
                vodTag = o.firstString("vod_tag", "vodTag"))
        } }
    }
    /** class style: {"type":"land","ratio":1.78} / "rect" / 顶层 styleType+ratio 别名。 */
    fun styleOf(o: JSONObject): Pair<String, Float> {
        val style = o.optJSONObject("style")
        val type = style?.firstString("type", "name")?.takeIf { it.isNotBlank() }
            ?: o.optString("style").trim().takeUnless { it.isBlank() || it == "null" }
            ?: o.firstString("styleType", "style_type")
        val rawRatio = style?.opt("ratio") ?: o.opt("ratio")
        val ratio = when (rawRatio) {
            is Number -> rawRatio.toFloat()
            is String -> rawRatio.trim().let { text ->
                if (":" in text || "：" in text) {
                    val parts = text.split(Regex("[:：]"))
                    val denominator = parts.getOrNull(1)?.toFloatOrNull() ?: 0f
                    if (denominator != 0f) (parts[0].toFloatOrNull() ?: 0f) / denominator else 0f
                } else text.toFloatOrNull() ?: 0f
            }
            else -> 0f
        }
        return type.orEmpty().lowercase() to ratio
    }
    fun filters(data: JSONObject, classIds: List<String> = emptyList()): Map<String,List<VodFilter>> =
        when (val raw = data.opt("filters")) {
            is JSONObject -> raw.keys().asSequence().associateWith { id ->
                dimensions(raw.optJSONArray(id) ?: raw.optJSONObject(id)?.let { JSONArray().put(it) }) }
            // list 形维度无分类归属，复制到各分类（与 bridge 归一口径一致）。
            is JSONArray -> dimensions(raw).let { dims ->
                if (dims.isEmpty()) emptyMap() else classIds.associateWith { dims } }
            else -> emptyMap()
        }
    private fun option(raw: Any?): FilterOption? = when (raw) {
        is JSONObject -> {
            val name = raw.firstString("n", "name", "label", "title", "text")
            val value = listOf("v", "value", "id", "val", "code")
                .firstOrNull { raw.has(it) && !raw.isNull(it) }?.let { raw.optString(it).trim() }
            val resolvedValue = value ?: name
            FilterOption(name.ifBlank { resolvedValue.ifBlank { "全部" } }, resolvedValue)
        }
        is String -> raw.trim().let { FilterOption(it.ifBlank { "全部" }, it) }
        is Number -> FilterOption(raw.toString(), raw.toString())
        else -> null
    }
    private fun dimensions(arr: JSONArray?): List<VodFilter> = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
        arr.optJSONObject(i)?.let { d ->
            val key = d.firstString("key", "id", "field", "code")
                .ifBlank { d.firstString("name", "title", "label") }
            if (key.isBlank()) return@let null
            val rawValues = listOf("value", "values", "options", "items", "list")
                .firstNotNullOfOrNull { field -> d.opt(field)?.takeUnless { d.isNull(field) } }
            val values = when (rawValues) {
                is JSONArray -> (0 until rawValues.length()).mapNotNull { j -> option(rawValues.opt(j)) }
                is String -> rawValues.split(if ("|" in rawValues) "|" else ",")
                    .map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { option(it) }
                is JSONObject -> listOfNotNull(option(rawValues))
                else -> emptyList()
            }.distinctBy { it.value }
            VodFilter(key, d.firstString("name", "title", "label").ifBlank { key }, values,
                init = listOf("init", "default", "selected", "initial")
                    .firstOrNull { d.has(it) && !d.isNull(it) }?.let { d.optString(it).trim() }.orEmpty())
        }
    }
    fun home(data: JSONObject, normalize: (String) -> String = { it }): HomeData {
        val arr = data.optJSONArray("class") ?: data.optJSONArray("classes")
        val classes = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            when (val entry = arr.opt(i)) {
                is JSONObject -> {
                    val id = entry.firstString("type_id", "typeId", "id", "tid", "value", "code")
                    val name = entry.firstString("type_name", "typeName", "name", "title", "label")
                    if (id.isBlank() && name.isBlank()) null else {
                        val (styleType, ratio) = styleOf(entry)
                        VodClass(id.ifBlank { name }, name.ifBlank { id },
                            entry.firstString("section", "group", "type_group"),
                            entry.firstString("channel"), entry.firstString("block"),
                            styleType = styleType, ratio = ratio,
                            tag = entry.firstString("vod_tag", "vodTag"))
                    }
                }
                is String -> entry.trim().takeIf { it.isNotEmpty() }?.let { VodClass(it, it) }
                else -> null
            }
        }.distinctBy { it.typeId }
        return HomeData(classes, list(data,normalize),
            filters(data, classes.map { it.typeId }),
            data.optJSONArray("exploreItems")?.toString().orEmpty())
    }
    fun page(data: JSONObject, page: Int, typeId: String = "", normalize: (String) -> String = { it }): PageData = PageData(
        list(data,normalize), data.optInt("page",page).takeIf { it > 0 } ?: page,
        // pagecount 缺失但 total/limit 齐时推算，避免分页误判已到底。
        data.optInt("pagecount").takeIf { it > 0 }
            ?: run { val total = data.optInt("total"); val limit = data.optInt("limit")
                if (total > 0 && limit > 0) (total + limit - 1) / limit else 0 },
        data.optInt("total"),data.optInt("limit"),
        when (val f = data.opt("filters") ?: data.opt("list_filters")) { is JSONArray -> dimensions(f); is JSONObject -> dimensions(f.optJSONArray(typeId)); else -> null },data.optString("msg"))
    fun player(data: JSONObject, normalize: (String) -> String = { it }, defaultHeaders: Map<String,String> = emptyMap()): PlayerData = PlayerData(
        normalize(PlayerResultRules.playUrl(data)), PlayerResultRules.parseFlag(data),
        defaultHeaders + PlayerResultRules.headers(data),
        PlayerResultRules.format(data), normalize(PlayerResultRules.subtitle(data)),
        normalize(PlayerResultRules.firstString(data, "danmaku", "danmu")),
        data.optString("contentType",data.optString("content_type")), data.optString("html"), data.optJSONArray("actions")?.toString().orEmpty())
}
