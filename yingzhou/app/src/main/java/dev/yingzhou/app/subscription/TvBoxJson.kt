package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import org.json.JSONObject
import org.json.JSONArray

/** Shared TVBox wire parser for JAR, T4 and CMS; normalizer belongs to the source instance. */
object TvBoxJson {
    /**
     * 字段类型混写打捞：字符串原样、数字转文本、数组取首个可用元素、
     * 对象取 url/src/href/name。旧版 optString 对数组/对象返回 JSON 文本，
     * vod_pic=["https://…"] 之类封面直接变乱码地址。空/"null" 一律视为缺失。
     */
    private fun textOf(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is String -> value.trim().takeUnless { it.equals("null", true) }.orEmpty()
        is Number, is Boolean -> value.toString()
        is JSONArray -> (0 until value.length()).firstNotNullOfOrNull {
            textOf(value.opt(it)).takeIf { text -> text.isNotBlank() }
        }.orEmpty()
        is JSONObject -> listOf("url", "src", "href", "name", "title")
            .firstNotNullOfOrNull { textOf(value.opt(it)).takeIf { text -> text.isNotBlank() } }
            .orEmpty()
        else -> ""
    }
    private fun JSONObject.firstString(vararg keys: String) = keys.firstNotNullOfOrNull { key ->
        textOf(opt(key)).takeIf { it.isNotBlank() }
    }.orEmpty()

    /** vod_play_from/vod_play_url 的数组形态拼回标准串：
     *  from 数组按 $$$ 分线；url 数组元素含 # 视为线路组（$$$ 拼），
     *  否则视为单线剧集（# 拼）。字符串形态原样（"null" 视为缺失）。 */
    private fun playField(value: Any?, isFrom: Boolean): String = when (value) {
        is JSONArray -> {
            val parts = (0 until value.length()).map { textOf(value.opt(it)) }
                .filter { it.isNotBlank() }
            when {
                parts.isEmpty() -> ""
                isFrom || parts.any { '#' in it || "$$$" in it } -> parts.joinToString("$$$")
                else -> parts.joinToString("#")
            }
        }
        else -> textOf(value)
    }

    /** 分页数字混写：123 / "123" / "1,234" / 123.0 都认，认不出为 0。 */
    private fun JSONObject.intField(vararg keys: String): Int {
        for (key in keys) {
            when (val value = opt(key)) {
                is Number -> return value.toInt()
                is String -> value.trim().replace(",", "").replace("，", "")
                    .toDoubleOrNull()?.let { return it.toInt() }
            }
        }
        return 0
    }

    /**
     * 运行时响应（CMS/T4/JAR 返回）统一入口：JSONP/var 赋值剥壳、注释与
     * 尾逗号清洗、顶层数组包 list、字符串化 JSON 再解一层。
     * 空/"null"/HTML 网页给人话错误，不把 JSONException 原文甩给用户，
     * 也不静默当空列表误报「没有内容」。emptyAsObject 供 JAR 空返回
     * （CatVod 默认空串是合法空结果）使用。
     */
    fun parseWireJson(text: String, emptyAsObject: Boolean = false): JSONObject {
        val trimmed = text.trimStart().removePrefix("\uFEFF").trim()
        if (trimmed.isEmpty() || trimmed.equals("null", true)) {
            if (emptyAsObject) return JSONObject()
            throw YingzhouException("站源返回为空，没有拿到数据，请稍后重试或换个站源")
        }
        if (trimmed.startsWith("<!doctype html", true) || trimmed.startsWith("<html", true))
            throw YingzhouException("站源返回的是网页而不是数据，可能被站方拦截或需要验证，请换网络或换个站源")
        val unwrapped = Regex(
            "(?s)^(?:[A-Za-z_$][\\w$]*\\s*\\(\\s*|(?:var|let|const)\\s+[A-Za-z_$][\\w$]*\\s*=\\s*)(\\{.*\\}|\\[.*\\])\\s*\\)?\\s*;?$")
            .matchEntire(trimmed)?.groupValues?.get(1) ?: trimmed
        val value = try {
            org.json.JSONTokener(SubscriptionDocument.clean(unwrapped)).nextValue()
        } catch (error: Exception) {
            if (error is YingzhouException) throw error
            throw YingzhouException("站源返回的数据无法解析，可能接口已失效，请换个站源", error.javaClass.simpleName)
        }
        return when (value) {
            is JSONObject -> value
            is JSONArray -> JSONObject().put("list", value)
            is String -> if (value.trimStart().startsWith("{") || value.trimStart().startsWith("["))
                parseWireJson(value, emptyAsObject)
            else throw YingzhouException("站源返回的数据无法解析，可能接口已失效，请换个站源")
            else -> if (emptyAsObject) JSONObject()
            else throw YingzhouException("站源返回的数据无法解析，可能接口已失效，请换个站源")
        }
    }
    /**
     * Book/video rows with structure-mismatch salvage: when the canonical
     * "list" array is absent, look in the containers other source families
     * use (data/books/items/result, or a keyed object) and accept the common
     * field aliases. Canonical payloads parse exactly as before.
     */
    private fun rows(data: JSONObject): JSONArray? {
        data.optJSONArray("list")?.let { return it }
        // list 是字符串化 JSON（"[{...}]"）的源真实存在，不解就是整页空。
        (data.opt("list") as? String)?.trim()?.takeIf { it.startsWith("[") || it.startsWith("{") }
            ?.let { raw ->
                runCatching { org.json.JSONTokener(SubscriptionDocument.clean(raw)).nextValue() }
                    .getOrNull()?.let { parsed ->
                        when (parsed) {
                            is JSONArray -> return parsed
                            is JSONObject -> rows(parsed)?.let { return it }
                            else -> Unit
                        }
                    }
            }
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
                o.firstString("vod_year", "year"), o.firstString("vod_area", "area"),
                o.firstString("type_name", "kind", "category", "genre"),
                o.firstString("vod_content", "intro", "description", "desc", "summary"),
                playField(o.opt("vod_play_from"), isFrom = true),
                playField(o.opt("vod_play_url"), isFrom = false),
                o.firstString("contentType", "content_type", "vod_type"),
                o.firstString("vod_author", "author", "book_author", "vod_actor", "vod_director"),
                o.firstString("vod_latest", "lastChapter", "last_chapter_title", "latest", "last_chapter", "vod_last"),
                o.firstString("wordCount", "word_count", "word_number", "vod_words"),
                o.optJSONArray("actions")?.toString().orEmpty(), o.firstString("detailHtml"),
                // 详情页字段（最小追加：命名参数，不动既有位置参数与解析行为）
                vodActor = o.firstString("vod_actor", "actor"),
                vodDirector = o.firstString("vod_director", "director"),
                vodScore = o.firstString("vod_score", "score"),
                vodDoubanScore = o.firstString("vod_douban_score", "douban_score"),
                vodBackdrop = normalize(o.firstString("vod_pic_slide", "vod_backdrop", "backdrop", "vod_pic_thumb")),
                vodLang = o.firstString("vod_lang", "lang"),
                vodDuration = o.firstString("vod_duration", "duration"),
                vodClass = o.firstString("vod_class", "class"),
                // 封面头对象形态 {"Referer":"…"} 保留 JSON 文本给图片层；
                // 字符串 "null" 视为缺失（旧版原样透传，图片层解析失败）。
                vodPicHeaders = when (val headers = o.opt("vod_pic_headers")) {
                    is JSONObject -> headers.toString()
                    else -> textOf(headers)
                },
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
        // class 键值对象形态 {"1":"电影","2":{"type_name":"剧集"}} 打捞为数组，
        // 键名补作 type_id；此前整页无分类。
        val keyedClass = (data.opt("class") as? JSONObject) ?: (data.opt("classes") as? JSONObject)
        val arr = data.optJSONArray("class") ?: data.optJSONArray("classes")
            ?: keyedClass?.let { keyed ->
                JSONArray().apply {
                    keyed.keys().forEach { id ->
                        when (val entry = keyed.opt(id)) {
                            is JSONObject -> put(JSONObject(entry.toString())
                                .apply { if (!has("type_id")) put("type_id", id) })
                            is String -> put(JSONObject().put("type_id", id).put("type_name", entry))
                            is Number -> put(JSONObject().put("type_id", id).put("type_name", entry.toString()))
                            else -> Unit
                        }
                    }
                }.takeIf { it.length() > 0 }
            }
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
        list(data,normalize), data.intField("page").takeIf { it > 0 } ?: page,
        // pagecount 缺失但 total/limit 齐时推算，避免分页误判已到底。
        data.intField("pagecount", "pageCount", "pages").takeIf { it > 0 }
            ?: run { val total = data.intField("total", "recordcount"); val limit = data.intField("limit", "pagesize")
                if (total > 0 && limit > 0) (total + limit - 1) / limit else 0 },
        data.intField("total", "recordcount"), data.intField("limit", "pagesize"),
        when (val f = data.opt("filters") ?: data.opt("list_filters")) { is JSONArray -> dimensions(f); is JSONObject -> dimensions(f.optJSONArray(typeId)); else -> null },
        data.firstString("msg", "message"))
    /**
     * CMS/T4 返回的相对封面/播放地址按接口地址解析（/upload/x.jpg、
     * ../play.m3u8、//cdn/x.jpg 此前原样透传，图片层与播放器都打不开）。
     * 已带 scheme 的（http/magnet/thunder/novel/pics/data 等）与裸 token
     * 不动，避免把磁力/协议地址改坏。
     */
    fun resolveRelative(base: String, value: String): String {
        val trimmed = value.trim()
        if (trimmed.isBlank()) return value
        if (!base.startsWith("http://", true) && !base.startsWith("https://", true)) return value
        if (Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(trimmed)) return value
        val relative = trimmed.startsWith("/") || trimmed.startsWith("./") ||
            trimmed.startsWith("../") || trimmed.startsWith("?") ||
            (trimmed.none { it.isWhitespace() } && ('/' in trimmed || '.' in trimmed))
        return if (relative) SubscriptionParser.resolve(base, trimmed) else value
    }

    fun player(data: JSONObject, normalize: (String) -> String = { it }, defaultHeaders: Map<String,String> = emptyMap()): PlayerData = PlayerData(
        normalize(PlayerResultRules.playUrl(data)), PlayerResultRules.parseFlag(data),
        defaultHeaders + PlayerResultRules.headers(data),
        PlayerResultRules.format(data), normalize(PlayerResultRules.subtitle(data)),
        normalize(PlayerResultRules.firstString(data, "danmaku", "danmu")),
        data.firstString("contentType", "content_type"), data.firstString("html"), data.optJSONArray("actions")?.toString().orEmpty())
}
