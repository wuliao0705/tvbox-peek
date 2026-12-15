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

enum class PushMode(val label: String) { DIRECT("直链"), PARSE("解析"), INTERFACE("接口"), MAGNET("磁力"), CLOUD("网盘") }
enum class InterfaceAction { MEDIA_JSON, IMPORT_CONFIG }

object PushPayloadCodec {
    private val media = Regex("(?i)\\.(m3u8|mpd|mp4|m4v|mkv|webm|mov|mp3|m4a|aac|flac|ogg|wav)(?:[?#]|$)")
    fun isMedia(url: String) = media.containsMatchIn(url)
    fun decode(input: String): PushPayload {
        val text = input.trim().removePrefix("\uFEFF")
        require(text.isNotEmpty()) { "请输入播放地址" }
        if (!text.startsWith("{")) return PushPayload(validateUrl(text))
        require(text.length <= 1024 * 1024) { "推送 JSON 超过 1 MiB" }
        val root = JsonParser.parseString(text).asJsonObject
        require(!root.has("sites") && !root.has("spider")) { "这是接口配置，请选择“导入配置”" }
        val obj = unwrap(root)
        fun string(name: String): String = obj.get(name)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val raw = string("url").ifBlank { string("playUrl") }
        require(raw.isNotBlank()) { "接口没有返回可播放的 url" }
        val headers = linkedMapOf<String, String>()
        listOf("headers", "header").forEach { name ->
            val value = obj.get(name)
            val map = when { value == null -> null; value.isJsonObject -> value.asJsonObject
                value.isJsonPrimitive -> runCatching { JsonParser.parseString(value.asString).asJsonObject }.getOrNull(); else -> null }
            map?.entrySet()?.forEach { (key, value) ->
                val v = if (value.isJsonPrimitive) value.asString else ""
                if (key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && key.lowercase() !in setOf("host", "content-length", "connection", "range") && '\r' !in v && '\n' !in v)
                    headers[key] = v
            }
        }
        return PushPayload(validateUrl(decodeAddress(raw)), string("title").ifBlank { string("name") },
            string("format").ifBlank { string("type") }, headers, string("parse").toIntOrNull() ?: 0)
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
        require(uri?.scheme?.lowercase() in setOf("http", "https", "content", "magnet")) { "支持 HTTP(S)、本地文件和 magnet 地址" }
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
