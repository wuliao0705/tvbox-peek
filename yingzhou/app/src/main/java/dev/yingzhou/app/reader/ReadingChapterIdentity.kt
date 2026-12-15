package dev.yingzhou.app.reader

import dev.yingzhou.app.player.PlaybackItem
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.security.MessageDigest

/** Declarative chapter identity only. PYTHON tokens remain opaque, including every '$'. */
object ReadingChapterIdentity {
    private data class Chapter(val url: String, val options: String)

    /** URL-safe, unpadded RFC4648; java.util.Base64 requires Android API26. */
    private fun decodeToken(token: String): ByteArray {
        require(token.length % 4 != 1)
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val output = java.io.ByteArrayOutputStream(token.length * 3 / 4)
        var bits = 0
        var buffer = 0
        token.forEach { char ->
            val value = alphabet.indexOf(char)
            require(value >= 0)
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) { bits -= 8; output.write((buffer ushr bits) and 255) }
        }
        require(bits == 0 || buffer and ((1 shl bits) - 1) == 0)
        return output.toByteArray()
    }

    private fun canonicalJson(value: Any?, depth: Int = 0): String {
        require(depth <= 32)
        return when (value) {
            is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(prefix = "{", postfix = "}") {
                JSONObject.quote(it) + ":" + canonicalJson(value.get(it), depth + 1)
            }
            is JSONArray -> (0 until value.length()).joinToString(prefix = "[", postfix = "]") { canonicalJson(value.get(it), depth + 1) }
            JSONObject.NULL -> "null"
            null -> "null"
            is String -> JSONObject.quote(value)
            else -> value.toString()
        }
    }

    private fun chapter(bookId: String, token: String): Chapter? = try {
        require(token.length in 1..8192 && token.matches(Regex("[a-zA-Z0-9_-]+")))
        val row = JSONArray(String(decodeToken(token), Charsets.UTF_8))
        require(row.length() in 3..5 && (0 until row.length()).all { row.get(it) is String })
        require(row.getString(0) == digest(bookId).take(16))
        if (row.length() == 5) require(row.getString(4) in setOf("novel", "pics", "audio", "video", "file"))
        val wireUrl = row.getString(1)
        val optionMarker = Regex(",\\s*\\{").find(wireUrl)
        val options = if (optionMarker == null) "" else canonicalJson(JSONObject(wireUrl.substring(optionMarker.range.first + 1).trim()) )
        val url = if (optionMarker == null) wireUrl else wireUrl.substring(0, optionMarker.range.first)
        val uri = URI(url)
        require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null)
        require(uri.port == -1 || uri.port in 0..65535)
        val scheme = uri.scheme.lowercase(Locale.ROOT)
        val authority = uri.rawAuthority.lowercase(Locale.ROOT).removeSuffix(if (scheme == "https") ":443" else ":80")
        Chapter(URI("$scheme://$authority${uri.rawPath.orEmpty()}${uri.rawQuery?.let { "?$it" }.orEmpty()}").normalize().toASCIIString(), options)
    } catch (_: Exception) { null }

    internal fun validSiteChapter(bookId: String, token: String, chapter: String, pageUrl: String): Boolean =
        aliceChapterNumber(bookId, token) == chapter &&
            Regex("https://(?:alicesw6[.]homes|www[.]alicesw[.]com)/read/([0-9]{1,20})(?:[?#].*)?")
                .matchEntire(pageUrl)?.groupValues?.get(1) == chapter

    /** The website reads the same numbered chapter as the imported source. Reject other origins and request options. */
    internal fun aliceChapterNumber(bookId: String, token: String): String? {
        val parsed = chapter(bookId, token) ?: return null
        if (parsed.options.isNotEmpty()) return null
        return Regex("https://alicesw6[.]homes/api/v1/chapters/([0-9]{1,20})(?:[?][^#]*)?")
            .matchEntire(parsed.url)?.groupValues?.get(1)
    }

    fun same(kind: String, bookId: String, previous: String, current: String): Boolean {
        if (previous.isBlank() || current.isBlank()) return false
        if (previous == current) return true
        if (kind != "LEGADO") return false
        val old = chapter(bookId, previous) ?: return false
        return old == chapter(bookId, current)
    }

    /** Prefer the retained line; never guess by a mutable chapter number or title. */
    fun find(kind: String, bookId: String, previous: String, group: Int,
             chapters: List<Triple<Int, Int, String>>): Pair<Int, Int>? {
        val match = chapters.firstOrNull { it.first == group && same(kind, bookId, previous, it.third) }
            ?: chapters.firstOrNull { same(kind, bookId, previous, it.third) }
        return match?.let { it.first to it.second }
    }

    internal fun stableHash(item: PlaybackItem): String? {
        if (item.sourceKind != "LEGADO") return null
        val chapter = chapter(item.vodId, item.episodeToken) ?: return null
        val identity = listOf("legado-chapter-v1", item.sourceId, item.vodId, chapter.url) +
            if (chapter.options.isEmpty()) emptyList() else listOf(chapter.options)
        return hash(identity)
    }

    internal fun legacyHash(item: PlaybackItem): String = legacyHash(item.sourceId, item.pythonPath,
        item.sourceExtend, item.vodId, item.groupIndex, item.episodeIndex, item.episodeToken)

    internal fun legacyHash(sourceId: String, path: String, extend: String, bookId: String,
                            group: Int, index: Int, token: String): String =
        hash(listOf(sourceId, path, extend, bookId, group.toString(), index.toString(), token))

    internal fun storageHash(item: PlaybackItem): String = stableHash(item) ?: legacyHash(item)

    private fun hash(parts: List<String>): String = digest(parts.joinToString("") { "${it.length}:$it" })
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
}
