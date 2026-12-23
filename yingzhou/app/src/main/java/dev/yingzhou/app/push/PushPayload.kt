package dev.yingzhou.app.push

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.yingzhou.app.data.PlayerData
import java.net.URI
import java.net.URLDecoder
import java.util.Base64

/** Wire decoding is independent of UI, current browsing source and Android WebView. */
data class PushPayload(val url: String, val title: String = "", val format: String = "",
    val headers: Map<String, String> = emptyMap(), val parse: Int = 0, val subtitle: String = "") {
    fun playerData() = PlayerData(url = url, header = headers, format = format, subtitle = subtitle)
}

enum class PushMode(val label: String) { DIRECT("直链"), PARSE("解析"), INTERFACE("接口"), MAGNET("磁力/电驴"), CLOUD("网盘") }
enum class InterfaceAction { MEDIA_JSON, IMPORT_CONFIG }

object PushPayloadCodec {
    /**
     * 直链判定与嗅探同一口径（SniffCandidateRules）：扩展名之外认
     * m.php?data= 伪装 HLS、/hls/、type=m3u8；.ts 分片与广告/统计不算。
     * 此前只认扩展名，parse 接口回伪装清单会被当网页送嗅探白等 20 秒。
     */
    fun isMedia(url: String): Boolean =
        SniffCandidateRules.isCandidate(url) ||
            url.trim().startsWith("content://") || url.trim().startsWith("file://")
    fun decode(input: String): PushPayload {
        val text = input.trim().removePrefix("\uFEFF")
        require(text.isNotEmpty()) { "请输入播放地址" }
        if (!text.startsWith("{")) return PushPayload(validateUrl(text))
        require(text.length <= 1024 * 1024) { "推送 JSON 超过 1 MiB" }
        val root = JsonParser.parseString(text).asJsonObject
        require(!root.has("sites") && !root.has("spider")) { "这是接口配置，请选择“导入配置”" }
        val obj = unwrap(root)
        fun string(name: String): String = obj.get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        // 部分解析/py 源 url 是数组（多清晰度）或 parse 是布尔 true，旧版直接判无 url/parse=0。
        val raw = string("url").ifBlank { string("playUrl") }.ifBlank {
            // url 数组元素可能是对象 {"url":".."}，url 本身也可能是对象。
            val node = obj.get("url") ?: obj.get("urls")
            when {
                node == null -> ""
                node.isJsonArray -> node.asJsonArray.firstNotNullOfOrNull { item ->
                    when {
                        item.isJsonPrimitive -> item.asString
                        item.isJsonObject -> listOf("url", "src", "href").firstNotNullOfOrNull { k ->
                            item.asJsonObject.get(k)?.takeIf { it.isJsonPrimitive }?.asString
                        }
                        else -> null
                    }?.takeIf { it.isNotBlank() }
                }.orEmpty()
                node.isJsonObject -> listOf("url", "src", "href").firstNotNullOfOrNull { k ->
                    node.asJsonObject.get(k)?.takeIf { it.isJsonPrimitive }?.asString
                }.orEmpty()
                else -> ""
            }
        }
        require(raw.isNotBlank()) { "接口没有返回可播放的 url" }
        val headers = linkedMapOf<String, String>()
        listOf("headers", "header").forEach { name ->
            val value = obj.get(name)
            // header 三形态：对象 / JSON 字符串 / 原始行串 "User-Agent: x\r\n.."，
            // 另有数组 ["User-Agent: x"]。行串此前整串丢弃。
            val pairs: List<Pair<String, String>> = when {
                value == null -> emptyList()
                value.isJsonObject -> value.asJsonObject.entrySet()
                    .map { (k, v) -> k to if (v.isJsonPrimitive) v.asString else "" }
                value.isJsonArray -> value.asJsonArray.mapNotNull { item ->
                    item.takeIf { it.isJsonPrimitive }?.asString
                        ?.takeIf { ':' in it }
                        ?.let { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
                }
                value.isJsonPrimitive -> {
                    val text = value.asString
                    runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
                        ?.entrySet()?.map { (k, v) -> k to if (v.isJsonPrimitive) v.asString else "" }
                        ?: text.lineSequence().map { it.trim() }.filter { ':' in it }
                            .map { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
                            .toList()
                }
                else -> emptyList()
            }
            pairs.forEach { (key, v) ->
                if (key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && key.lowercase() !in setOf("host", "content-length", "connection", "range") && '\r' !in v && '\n' !in v)
                    headers[key] = v
            }
        }
        return PushPayload(validateUrl(decodeAddress(raw)), string("title").ifBlank { string("name") },
            string("format").ifBlank { string("type") }, headers, parseFlag(obj),
            subtitle = listOf("subtitle", "subt").firstNotNullOfOrNull { n ->
                string(n).trim().takeIf { it.isNotEmpty() && it != "null" } }.orEmpty())
    }
    /** parse 形态兼容：1/"1"/true/"true" 都算需解析；jx 同义字段一并认。 */
    private fun parseFlag(obj: JsonObject): Int {
        for (name in listOf("parse", "jx")) {
            val value = obj.get(name) ?: continue
            if (!value.isJsonPrimitive) continue
            val prim = value.asJsonPrimitive
            when {
                prim.isBoolean -> if (prim.asBoolean) return 1
                prim.isNumber -> if (prim.asInt != 0) return prim.asInt
                prim.isString -> {
                    val text = prim.asString.trim().lowercase()
                    if (text == "true") return 1
                    text.toIntOrNull()?.let { if (it != 0) return it }
                }
            }
        }
        return 0
    }
    private fun unwrap(root: JsonObject): JsonObject {
        if (root.has("url") || root.has("playUrl")) return root
        listOf("data", "playerContent", "result").forEach { key ->
            root.get(key)?.let { value ->
                if (value.isJsonObject) return unwrap(value.asJsonObject)
                if (value.isJsonPrimitive && value.asString.trim().startsWith("{"))
                    return unwrap(JsonParser.parseString(value.asString).asJsonObject)
            }
        }
        return root
    }
    fun decodeAddress(raw: String): String {
        var value = raw.replace("\\/", "/").replace("&amp;", "&")
        repeat(3) {
            if (value.startsWith("http://") || value.startsWith("https://") || value.startsWith("content://")) return value
            value = when {
                value.startsWith("http%", true) || value.startsWith("content%", true) -> URLDecoder.decode(value, "UTF-8")
                value.startsWith("base64:") -> String(Base64.getDecoder().decode(value.substring(7)), Charsets.UTF_8)
                value.matches(Regex("[A-Za-z0-9+/=_-]+")) -> runCatching { String(Base64.getDecoder().decode(value), Charsets.UTF_8) }.getOrDefault(value)
                else -> value
            }
        }
        return value
    }
    fun validateUrl(value: String): String {
        require(value.length <= 65536 && value.none { it == '\r' || it == '\n' }) { "播放地址格式无效" }
        val uri = runCatching { URI(value) }.getOrNull()
        require(uri?.scheme?.lowercase() in setOf("http", "https", "content", "file", "magnet")) { "支持 HTTP(S)、本地文件和 magnet 地址" }
        if (uri?.scheme?.lowercase() in setOf("http", "https", "content"))
            require(!uri?.host.isNullOrBlank() && uri?.rawUserInfo == null) { "播放地址缺少主机名或包含不支持的账号信息" }
        return value
    }
    /** Common plain/percent/base64 player JSON scripts, with no JavaScript evaluation. */
    fun scriptPayload(html: String): PushPayload? {
        val candidates = Regex("(?is)(?:player_[a-z0-9_]+|playerContent|player)\\s*=\\s*(\\{.{1,262144}?\\})\\s*[;<]")
            .findAll(html).map { it.groupValues[1] }
        candidates.forEach { raw -> runCatching { decode(raw) }.getOrNull()?.let { return it } }
        Regex("(?is)<script[^>]*type=[\"']application/json[\"'][^>]*>(.{1,262144}?)</script>")
            .findAll(html).forEach { runCatching { decode(it.groupValues[1]) }.getOrNull()?.let { value -> return value } }
        Regex("(?i)(?:https?:[\\\\/]{2}|https?%3[aA]%2[fF]%2[fF])[a-zA-Z0-9%_~:/?&=+.,;@!$()*#\\\\-]+")
            .findAll(html).forEach { match ->
                val value = decodeAddress(match.value)
                if (isMedia(value)) return runCatching { PushPayload(validateUrl(value)) }.getOrNull()
            }
        return null
    }
}
