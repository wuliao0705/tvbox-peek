package dev.yingzhou.app.subscription

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
/**
 * playerContent 返回形态归一（py/JAR/T4/parse 共用，纯逻辑可单测）。
 * 此前各处只认 optString("url")+optInt("parse")+header 对象：
 * parse=true/"1"、url 数组（多清晰度）、playUrl、headers 复数、
 * jx 同义字段、subtitle 数组全被丢弃，表现为「接口播放不了/无字幕」。
 */
object PlayerResultRules {

    /** parse/jx：1/"1"/true/"true"/2 都算需解析；0/false/"0"/缺失为直链。 */
    fun parseFlag(obj: JSONObject): Int {
        for (name in listOf("parse", "jx")) {
            if (!obj.has(name) || obj.isNull(name)) continue
            when (val v = obj.opt(name)) {
                is Boolean -> if (v) return 1
                is Number -> if (v.toInt() != 0) return v.toInt()
                is String -> {
                    val t = v.trim().lowercase()
                    if (t == "true") return 1
                    t.toIntOrNull()?.let { if (it != 0) return it }
                }
            }
        }
        return 0
    }

    /** 首个非空字符串字段；值是数组时取首个非空字符串元素（多清晰度/多字幕形态）。 */
    fun firstString(obj: JSONObject, vararg names: String): String {
        for (name in names) {
            if (!obj.has(name) || obj.isNull(name)) continue
            when (val v = obj.opt(name)) {
                is String -> v.trim().takeIf { it.isNotEmpty() && it != "null" }?.let { return it }
                is JSONArray -> for (i in 0 until v.length()) {
                    val item = v.opt(i)
                    val text = when (item) {
                        is String -> item
                        is JSONObject -> firstString(item, "url", "src", "href")
                        else -> ""
                    }.trim()
                    if (text.isNotEmpty() && text != "null") return text
                }
                is Number -> return v.toString()
                // url 是对象形态 {"url":{"url":".."}} / {"url":{"src":".."}}
                is JSONObject -> firstString(v, "url", "src", "href", "playUrl")
                    .takeIf { it.isNotEmpty() }?.let { return it }
            }
        }
        return ""
    }

    fun playUrl(obj: JSONObject): String =
        firstString(obj, "url", "playUrl", "play_url", "src", "urls", "videoUrl", "video_url", "m3u8", "link")

    /** header 与 headers 双写合并（后者优先），对象或 JSON 字符串都认；空值保留
     * （显式空 Referer 是抑制信号，normalizeHeaders 据此不兜底）。 */
    fun headers(obj: JSONObject): Map<String, String> =
        SubscriptionParser.headers(obj.opt("header")) +
            SubscriptionParser.headers(obj.opt("headers"))

    fun format(obj: JSONObject): String =
        firstString(obj, "format", "type").takeIf {
            it.lowercase() in setOf("m3u8", "hls", "mpd", "dash", "mp4", "mkv", "webm", "mov", "flv") ||
                '/' in it
        }.orEmpty()

    fun subtitle(obj: JSONObject): String = firstString(obj, "subtitle", "subt", "subtitles")
}
