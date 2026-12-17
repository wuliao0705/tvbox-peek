package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.player.PlaybackItem
import dev.yingzhou.app.reader.legado.ReadingMediaTypes
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder

sealed interface ResolvedDocument {
    val title: String
    data class Text(override val title: String, val content: String, val incomplete: Boolean = false) : ResolvedDocument
    data class Images(override val title: String, val pages: List<String>) : ResolvedDocument
}
class ReaderException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Pure protocol parser. Never URL-decode a signed image URL or treat '+' as space. */
object ReaderProtocol {
    const val MAX_TEXT = 2 * 1024 * 1024
    const val MAX_EMBEDDED = 8 * 1024 * 1024
    const val MAX_PAGES = 10000
    fun kind(item: PlaybackItem): ContentKind = kind(item.data.url,
        item.data.contentType.takeIf { ReadingMediaTypes.declaredKind(it) != null }
            ?: item.data.format.takeIf { ReadingMediaTypes.declaredKind(it) != null }
            ?: item.data.contentType.takeIf { it.isNotBlank() }
            ?: item.vod.contentType,
        item.pythonPath.ifBlank { item.subscriptionSite?.name.orEmpty() }.ifBlank { item.sourceId })

    @Suppress("UNUSED_PARAMETER") // Signature retained; source names cannot classify mixed results.
    fun kind(url: String, declared: String = "", source: String = ""): ContentKind {
        val raw = url.trimStart()
        if (raw.startsWith("novel://", true)) return ContentKind.TEXT
        if (raw.startsWith("pics://", true)) return ContentKind.IMAGES
        if (!raw.startsWith("http", true) && !raw.startsWith("proxy://", true)) {
            val envelope = (try { decodePayload(raw) } catch (_: ReaderException) { raw }).trimStart()
            if (envelope.startsWith("{")) {
                val obj = try { JSONObject(envelope) } catch (_: Exception) { null }
                if (obj != null && (obj.has("content") || obj.has("text") || obj.has("body"))) return ContentKind.TEXT
                if (obj != null && (obj.has("images") || obj.has("pics"))) return ContentKind.IMAGES
            }
            if (envelope.startsWith("[")) return ContentKind.IMAGES
            if ('\n' in envelope || envelope.startsWith("<p", true) || envelope.startsWith("<div", true)) return ContentKind.TEXT
        }
        // Inspect the actual path, never a signed query parameter such as ?cover=x.jpg.
        ReadingMediaTypes.urlKind(raw)?.let { return it }
        ReadingMediaTypes.declaredKind(declared)?.let { return it }
        // No whole-source fallback: mixed and untyped items await their actual resolved result.
        // LEGADO unknown results are rejected explicitly by validateChapter before reaching here.
        return ContentKind.VIDEO
    }

    /** Accept TVBox's header object, JSON string, blank and legacy CRLF lines. */
    fun headerString(value: Any?): Map<String, String> {
        val map: Map<String, String> = when (value) {
            null, JSONObject.NULL -> emptyMap()
            is Map<*, *> -> value.entries.associate { it.key.toString() to it.value.toString() }
            is JSONObject -> value.keys().asSequence().associateWith { value.optString(it) }
            is String -> {
                val s = value.trim()
                if (s.isBlank() || s == "{}" || s == "null") emptyMap()
                else if (s.startsWith("{")) try { headerString(JSONObject(s)) } catch (_: Exception) { throw ReaderException("源请求头 JSON 无效") }
                else s.lineSequence().mapNotNull { line ->
                    val at = line.indexOf(':'); if (at > 0) line.substring(0, at).trim() to line.substring(at + 1).trim() else null
                }.toMap()
            }
            else -> throw ReaderException("源请求头格式无效")
        }
        return map.filter { (key, v) -> key.isNotBlank() && key.all { it.code in 33..126 && it != ':' } && '\r' !in v && '\n' !in v }
    }

    fun decodePayload(raw: String): String {
        val trimmed = raw.trimStart()
        // Only a whole encoded envelope, never arbitrary percent text or inner URLs.
        return if (Regex("(?i)^%(7b|5b|3c|e[0-9a-f]|[c-d][0-9a-f])").containsMatchIn(trimmed))
            try { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }
            catch (_: IllegalArgumentException) { throw ReaderException("正文编码无效") }
        else raw
    }

    fun text(raw: String, title: String = ""): ResolvedDocument.Text {
        if (raw.length > MAX_TEXT) throw ReaderException("章节超过 2 MiB 上限")
        val body = decodePayload(raw.removePrefixIgnoreCase("novel://")).removePrefix("\uFEFF")
        var name = title
        var content = body
        var incomplete = false
        if (body.trimStart().startsWith("{")) {
            val obj = try { JSONObject(body) } catch (_: Exception) { throw ReaderException("章节 JSON 无效") }
            if (obj.has("error") && obj.opt("error") !in listOf(null, JSONObject.NULL, "", false))
                throw ReaderException("源报告章节加载失败")
            name = obj.optString("title").ifBlank { title }
            val value = obj.opt("content") ?: obj.opt("text") ?: obj.opt("body")
                ?: throw ReaderException("章节缺少正文")
            content = if (value is JSONArray) (0 until value.length()).joinToString("\n") { value.optString(it) }
                else if (value == JSONObject.NULL) "" else value.toString()
            incomplete = obj.optBoolean("incomplete", false) || (obj.has("complete") && !obj.optBoolean("complete", true))
        }
        content = ReaderHtml.text(content).replace("\r\n", "\n").replace('\r', '\n').trim('\n', ' ', '\t')
        if (content.isBlank() || !TextPagination.hasVisibleText(content))
            throw ReaderException("本章没有可阅读的正文")
        if (name in setOf("错误", "参数错误", "加载失败", "获取失败") ||
            content in setOf("（本章内容为空或需登录）", "章节参数解析失败", "无法获取章节内容", "内容获取失败，请稍后重试"))
            throw ReaderException("源未提供可用正文，请重试或选择其他章节")
        return ResolvedDocument.Text(name, content, incomplete)
    }

    fun images(raw: String): List<String> {
        val body = raw.removePrefixIgnoreCase("pics://").trim()
        // imageDecode 解密后的图以 data:image 内嵌（单张与总量均有界，见下）；
        // 纯 URL 目录仍守 2 MiB，含内嵌图时放宽到 8 MiB（内存 LRU 同量级）。
        val limit = if (body.contains("data:image/", ignoreCase = true)) MAX_EMBEDDED else MAX_TEXT
        if (body.length > limit) throw ReaderException("图片目录超过上限")
        val pages = if (body.startsWith("[")) {
            val a = try { JSONArray(body) } catch (_: Exception) { throw ReaderException("图片列表 JSON 无效") }
            (0 until a.length()).map { a.optString(it) }
        } else body.split(Regex("&&|#(?=(?:https?://|proxy://))"))
        if (pages.size > MAX_PAGES) throw ReaderException("图片目录超过 10000 张，请分组阅读")
        val result = pages.map { it.trim() }.filter { it.isNotEmpty() }
        if (result.isEmpty()) throw ReaderException("本话没有图片")
        if (result.any { page ->
                !page.startsWith("http://", true) && !page.startsWith("https://", true) &&
                    !page.startsWith("proxy://", true) && !isEmbeddedImage(page)
            })
            throw ReaderException("图片地址无效；源必须返回完整 HTTP(S)、宿主代理或内嵌图片地址")
        return result
    }

    /** imageDecode 内嵌图：仅栅格图 base64，单张 ≤1.5M 字符，svg 不进漫画页。 */
    fun isEmbeddedImage(page: String): Boolean =
        page.length <= 1_500_000 &&
            Regex("(?i)^data:image/(png|jpeg|jpg|gif|webp|avif);base64,[A-Za-z0-9+/=]+$")
                .matches(page)
    private fun String.removePrefixIgnoreCase(prefix: String) = if (startsWith(prefix, true)) substring(prefix.length) else this
}
