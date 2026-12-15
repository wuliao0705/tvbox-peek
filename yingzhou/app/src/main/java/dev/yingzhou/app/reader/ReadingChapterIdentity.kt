package dev.yingzhou.app.reader

import dev.yingzhou.app.player.PlaybackItem
import org.json.JSONArray
import java.net.URI
import java.security.MessageDigest

/** Declarative chapter identity only. PYTHON tokens remain opaque, including every '$'. */
object ReadingChapterIdentity {
    private data class Chapter(val url: String)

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

    private fun chapter(bookId: String, token: String): Chapter? = try {
        require(token.length in 1..8192 && token.matches(Regex("[a-zA-Z0-9_-]+")))
        val row = JSONArray(String(decodeToken(token), Charsets.UTF_8))
        require(row.length() in 3..4 && (0..2).all { row.get(it) is String })
        require(row.getString(0) == digest(bookId).take(16))
        if (row.length() == 4) require(row.get(3) is String)
        val uri = URI(row.getString(1))
        require(uri.scheme in listOf("http", "https") && !uri.host.isNullOrBlank() && uri.rawUserInfo == null)
        require(uri.port == -1 || uri.port == if (uri.scheme == "https") 443 else 80)
        val authority = uri.rawAuthority.lowercase().removeSuffix(if (uri.scheme == "https") ":443" else ":80")
        Chapter(URI("${uri.scheme}://$authority${uri.rawPath.orEmpty()}${uri.rawQuery?.let { "?$it" }.orEmpty()}").normalize().toASCIIString())
    } catch (_: Exception) { null }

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
        val url = chapter(item.vodId, item.episodeToken)?.url ?: return null
        return hash(listOf("legado-chapter-v1", item.sourceId, item.vodId, url))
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
