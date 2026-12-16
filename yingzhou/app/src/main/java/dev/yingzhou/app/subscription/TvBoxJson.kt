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
        for (key in listOf("data", "books", "items", "result", "results", "rows")) {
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
                updateTime = o.firstString("updateTime", "vod_update_time", "update_time", "lastUpdateTime"))
        } }
    }
    fun filters(data: JSONObject): Map<String,List<VodFilter>> {
        val obj = data.optJSONObject("filters") ?: return emptyMap()
        return obj.keys().asSequence().associateWith { id -> dimensions(obj.optJSONArray(id)) }
    }
    private fun dimensions(arr: JSONArray?): List<VodFilter> = if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
        arr.optJSONObject(i)?.let { d ->
            val values = d.optJSONArray("value")
            VodFilter(d.optString("key"), d.optString("name"), if (values == null) emptyList() else (0 until values.length()).mapNotNull { j ->
                values.optJSONObject(j)?.let { FilterOption(it.optString("n"),it.optString("v")) }
            })
        }
    }
    fun home(data: JSONObject, normalize: (String) -> String = { it }): HomeData {
        val arr = data.optJSONArray("class")
        return HomeData(if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { VodClass(it.optString("type_id"),it.optString("type_name"),
                it.firstString("section", "group", "type_group"), it.firstString("channel"), it.firstString("block")) }
        }, list(data,normalize),filters(data), data.optJSONArray("exploreItems")?.toString().orEmpty())
    }
    fun page(data: JSONObject, page: Int, typeId: String = "", normalize: (String) -> String = { it }): PageData = PageData(
        list(data,normalize), data.optInt("page",page), data.optInt("pagecount"),data.optInt("total"),data.optInt("limit"),
        when (val f = data.opt("filters") ?: data.opt("list_filters")) { is JSONArray -> dimensions(f); is JSONObject -> dimensions(f.optJSONArray(typeId)); else -> null },data.optString("msg"))
    fun player(data: JSONObject, normalize: (String) -> String = { it }, defaultHeaders: Map<String,String> = emptyMap()): PlayerData = PlayerData(
        normalize(data.optString("url")),data.optInt("parse"),defaultHeaders + SubscriptionParser.headers(data.opt("header")),
        data.optString("format"),normalize(data.optString("subtitle",data.optString("subt"))),normalize(data.optString("danmaku")),
        data.optString("contentType",data.optString("content_type")), data.optString("html"), data.optJSONArray("actions")?.toString().orEmpty())
}
